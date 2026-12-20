package com.maino.evolve.automation

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Loads versioned wire metadata generated from an authorized Automate APK.
 *
 * The sidecar digest verifies schema/sidecar consistency; it does not
 * cryptographically authenticate the APK, generator, or schema publisher.
 * Bundled assets are trusted only through the signed MAINO EVOLVE release.
 */
internal object AutomateFloSchemaJson {
    private const val MAX_SCHEMA_BYTES = 10 * 1024 * 1024
    private const val MAX_SCHEMA_ENTRIES = 20_000
    private const val MAX_OPS_PER_ENTRY = 2_000
    private const val MAX_PROVENANCE_BYTES = 64 * 1024
    private val SHA256 = "[0-9a-fA-F]{64}".toRegex()

    private val primitiveClasses = setOf(
        "java.lang.Boolean", "java.lang.Byte", "java.lang.Character",
        "java.lang.Short", "java.lang.Double", "java.lang.Float",
        "java.lang.Integer", "java.lang.Long", "java.lang.String", "I3.b",
        "boolean[]", "byte[]", "char[]", "short[]", "double[]",
        "float[]", "int[]", "long[]"
    )
    private val builtinNames = setOf(
        "array", "list_expr", "dict", "bigint", "bigint_literal",
        "interp_string", "samples_u8", "samples_f32", "PLUGIN_DECISION",
        "PLUGIN_ACTION", "PLUGIN_ACTION_CONTINUITY", "STMT_X"
    )

    fun parseVerified(schemaJson: String, provenanceJson: String): FloWireSchema {
        require(provenanceJson.toByteArray(Charsets.UTF_8).size <= MAX_PROVENANCE_BYTES) {
            "Automate .flo schema provenance exceeds the 64 KB limit."
        }
        val provenance = JSONObject(provenanceJson)
        val allowed = setOf(
            "automate_version", "format_version", "apk_sha256", "generator_source",
            "generator_version", "schema_entries", "schema_sha256"
        )
        val unknown = provenance.keys().asSequence().filterNot { it in allowed }.toList()
        require(unknown.isEmpty()) {
            "Unknown schema provenance fields: " + unknown.joinToString()
        }
        fun requiredString(key: String): String {
            val value = provenance.opt(key)
            require(value is String && value.isNotBlank()) {
                "Schema provenance field '$key' must be a non-empty string."
            }
            return value
        }
        val automateVersion = requiredString("automate_version")
        val generatorSource = requiredString("generator_source")
        val generatorVersion = requiredString("generator_version")
        require(automateVersion.length <= 128 && generatorSource.length <= 2048 && generatorVersion.length <= 64) {
            "Schema provenance string metadata exceeds its size limit."
        }
        val formatValue = provenance.opt("format_version")
        require(formatValue is Int || formatValue is Long) {
            "Schema provenance format_version must be an integer."
        }
        require((formatValue as Number).toLong() in 0L..0xffffL) {
            "Schema provenance format_version is outside the unsigned 16-bit range."
        }
        val entryCountValue = provenance.opt("schema_entries")
        require(entryCountValue is Int || entryCountValue is Long) {
            "Schema provenance schema_entries must be an integer."
        }
        val entryCount = (entryCountValue as Number).toLong()
        require(entryCount in 1L..MAX_SCHEMA_ENTRIES.toLong()) {
            "Schema provenance schema_entries is outside the supported range."
        }
        val apkHash = requiredString("apk_sha256")
        val schemaHash = requiredString("schema_sha256")
        require(SHA256.matches(apkHash) && SHA256.matches(schemaHash)) {
            "Schema provenance hashes must be 64-character hexadecimal SHA-256 values."
        }
        val actualHash = MessageDigest.getInstance("SHA-256")
            .digest(schemaJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        require(actualHash.equals(schemaHash, ignoreCase = true)) {
            "Automate .flo schema digest does not match its provenance sidecar."
        }
        val schema = parse(schemaJson)
        require(schema.entries.size.toLong() == entryCount) {
            "Automate .flo schema entry count does not match its provenance sidecar."
        }
        return schema
    }

    fun parse(json: String): FloWireSchema {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_SCHEMA_BYTES) {
            "Automate .flo schema exceeds the 10 MB limit."
        }
        val root = JSONObject(json)
        require(root.length() in 1..MAX_SCHEMA_ENTRIES) {
            "Automate .flo schema has an invalid number of entries."
        }
        val entries = LinkedHashMap<Int, FloWireSchemaEntry>(root.length())
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val typeId = key.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid .flo schema type ID: " + key)
            require(typeId > 0) { "Automate .flo schema type IDs must be positive." }
            require(typeId > 0 && typeId.toString() == key) {
                "Automate .flo schema type IDs must be canonical positive integers: " + key
            }
            val record = root.optJSONObject(key)
                ?: throw IllegalArgumentException("Schema entry is not an object: " + key)
            val allowedEntryKeys = setOf("id", "cls", "kind", "ops", "builtin")
            val unknownEntryKeys = record.keys().asSequence().filterNot { it in allowedEntryKeys }.toList()
            require(unknownEntryKeys.isEmpty()) {
                "Unknown schema entry fields for type $typeId: " + unknownEntryKeys.joinToString()
            }
            val declaredIdValue = record.opt("id")
            require(
                (declaredIdValue is Int || declaredIdValue is Long) &&
                    (declaredIdValue as Number).toLong() == typeId.toLong()
            ) {
                "Schema key must match a declared integer type ID: " + key
            }
            val className = record.opt("cls") as? String
                ?: throw IllegalArgumentException("Schema entry has no string class name: " + key)
            require(className.isNotBlank()) { "Schema entry has no class name: " + key }
            val kindName = (record.opt("kind") as? String)?.uppercase()
                ?: throw IllegalArgumentException("Schema entry has no string kind: " + key)
            val kind = when (kindName) {
                "STRUCT" -> FloWireSchemaEntry.Kind.STRUCT
                "SINGLETON" -> FloWireSchemaEntry.Kind.SINGLETON
                "OBJARRAY" -> FloWireSchemaEntry.Kind.OBJECT_ARRAY
                "PRIM" -> FloWireSchemaEntry.Kind.PRIMITIVE
                "BUILTIN" -> FloWireSchemaEntry.Kind.BUILTIN
                "MANUAL" -> throw IllegalArgumentException("Schema entry has no verified wire layout: " + key)
                else -> throw IllegalArgumentException("Unsupported .flo schema kind: " + kindName)
            }
            val opsValue = record.opt("ops")
            require(!record.has("ops") || opsValue is JSONArray) {
                "Schema operations must be an array: " + key
            }
            val opsJson = opsValue as? JSONArray ?: JSONArray()
            require(opsJson.length() <= MAX_OPS_PER_ENTRY) {
                "Schema entry exceeds the operation limit: " + key
            }
            val operations = ArrayList<FloWireOp>(opsJson.length())
            val fieldWindows = HashMap<String, MutableList<IntRange>>()
            for (index in 0 until opsJson.length()) {
                val op = opsJson.optJSONObject(index)
                    ?: throw IllegalArgumentException("Invalid schema operation at index " + index)
                val allowedOperationKeys = setOf("f", "op", "cast", "min", "max", "legacy2")
                val unknownOperationKeys = op.keys().asSequence()
                    .filterNot { it in allowedOperationKeys }.toList()
                require(unknownOperationKeys.isEmpty()) {
                    "Unknown schema operation fields: " + unknownOperationKeys.joinToString()
                }
                val field = op.opt("f") as? String
                    ?: throw IllegalArgumentException("Schema operation has no string field name.")
                require(field.isNotBlank()) { "Schema operation has no field name." }
                val wireName = op.opt("op") as? String
                    ?: throw IllegalArgumentException("Schema operation has no string wire operation: " + field)
                val wireKind = parseWireKind(wireName)
                val castValue = op.opt("cast")
                require(castValue == null || castValue is String) {
                    "Schema cast metadata must be a string: " + field
                }
                val cast = (castValue as? String)?.also {
                    require(it.isNotBlank() && it.length <= 128) {
                        "Schema cast metadata is blank or too long: " + field
                    }
                }
                if (cast == "statement") require(wireKind == FloWireOp.Kind.OBJECT) {
                    "Statement ports must use object wire fields: " + field
                }
                val minValue = op.opt("min")
                val maxValue = op.opt("max")
                require(minValue == null || minValue is Int || minValue is Long) {
                    "Schema minimum version must be an integer: " + field
                }
                require(maxValue == null || maxValue is Int || maxValue is Long) {
                    "Schema maximum version must be an integer: " + field
                }
                val minLong = (minValue as? Number)?.toLong() ?: 0L
                val maxLong = (maxValue as? Number)?.toLong() ?: 0xffffL
                require(minLong in 0L..0xffffL && maxLong in minLong..0xffffL) {
                    "Invalid version gates for schema field: " + field
                }
                val minVersion = minLong.toInt()
                val maxVersion = maxLong.toInt()
                // A field may legitimately be encoded differently in disjoint format
                // ranges. Reject only overlapping read windows, which would consume
                // the same field twice in at least one version.
                val windows = fieldWindows.getOrPut(field) { mutableListOf() }
                require(windows.none { minVersion <= it.last && it.first <= maxVersion }) {
                    "Overlapping .flo schema reads for field '$field' in type $typeId."
                }
                windows += minVersion..maxVersion
                val legacyValue = op.opt("legacy2")
                require(!op.has("legacy2") || legacyValue is Int || legacyValue is Long) {
                    "Legacy pair version must be an integer: " + field
                }
                val legacyLong = (legacyValue as? Number)?.toLong()
                require(legacyLong == null || legacyLong in 0L..0xffffL) {
                    "Legacy pair version is outside the supported range: " + field
                }
                val legacyPair = legacyLong?.toInt()
                if (legacyPair != null) {
                    require(wireKind == FloWireOp.Kind.VARARGS && legacyPair >= 0) {
                        "Legacy pair metadata is valid only for varargs fields."
                    }
                }
                operations += FloWireOp(field, wireKind, minVersion, maxVersion, legacyPair, cast)
            }

            when (kind) {
                FloWireSchemaEntry.Kind.STRUCT -> require(operations.isNotEmpty()) {
                    "Struct schema entry has no verified field operations: " + key
                }
                else -> require(operations.isEmpty()) {
                    "Non-struct schema entry must not declare struct field operations: " + key
                }
            }
            if (kind == FloWireSchemaEntry.Kind.PRIMITIVE) {
                require(className in primitiveClasses) {
                    "Unsupported Automate .flo primitive class '$className'."
                }
            }
            val builtinValue = record.opt("builtin")
            require(builtinValue == null || builtinValue is String) {
                "Schema builtin handler must be a string: " + key
            }
            val builtin = (builtinValue as? String)?.takeIf { it.isNotBlank() }
            if (kind == FloWireSchemaEntry.Kind.BUILTIN) {
                require(builtin != null && builtin in builtinNames) {
                    "Unsupported or unverified .flo builtin: " + (builtin ?: "<missing>")
                }
            } else {
                require(builtin == null) {
                    "Only builtin schema entries may declare a builtin handler: " + key
                }
            }
            require(entries.put(typeId, FloWireSchemaEntry(typeId, className, kind, operations, builtin)) == null) {
                "Duplicate .flo schema type ID: " + typeId
            }
        }
        return FloWireSchema(entries)
    }

    private fun parseWireKind(name: String): FloWireOp.Kind = when (name) {
        "obj" -> FloWireOp.Kind.OBJECT
        "svar32" -> FloWireOp.Kind.SVAR32
        "svar64" -> FloWireOp.Kind.SVAR64
        "uvar32" -> FloWireOp.Kind.UVAR32
        "utf" -> FloWireOp.Kind.UTF
        "utf_null" -> FloWireOp.Kind.UTF_NULL
        "f32" -> FloWireOp.Kind.F32
        "f64" -> FloWireOp.Kind.F64
        "i16" -> FloWireOp.Kind.I16
        "i32" -> FloWireOp.Kind.I32
        "i64" -> FloWireOp.Kind.I64
        "u8" -> FloWireOp.Kind.U8
        "parcel" -> FloWireOp.Kind.PARCEL
        "convtype" -> FloWireOp.Kind.CONVTYPE
        "objarray" -> FloWireOp.Kind.OBJECT_ARRAY
        "varargs" -> FloWireOp.Kind.VARARGS
        "kvpairs" -> FloWireOp.Kind.KEY_VALUE_PAIRS
        else -> throw IllegalArgumentException("Unsupported .flo wire operation: " + name)
    }
}
