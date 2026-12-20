package com.maino.evolve.automation

import org.json.JSONArray
import org.json.JSONObject

/** Loads versioned wire metadata generated from an authorized Automate APK. */
internal object AutomateFloSchemaJson {
    private const val MAX_SCHEMA_BYTES = 10 * 1024 * 1024
    private const val MAX_SCHEMA_ENTRIES = 20_000
    private const val MAX_OPS_PER_ENTRY = 2_000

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
            val record = root.optJSONObject(key)
                ?: throw IllegalArgumentException("Schema entry is not an object: " + key)
            val declaredId = record.optInt("id", typeId)
            require(declaredId == typeId) { "Schema key does not match declared type ID: " + key }
            val className = record.optString("cls")
            require(className.isNotBlank()) { "Schema entry has no class name: " + key }
            val kindName = record.optString("kind").uppercase()
            val kind = when (kindName) {
                "STRUCT" -> FloWireSchemaEntry.Kind.STRUCT
                "SINGLETON" -> FloWireSchemaEntry.Kind.SINGLETON
                "OBJARRAY" -> FloWireSchemaEntry.Kind.OBJECT_ARRAY
                "PRIM" -> FloWireSchemaEntry.Kind.PRIMITIVE
                "BUILTIN" -> FloWireSchemaEntry.Kind.BUILTIN
                "MANUAL" -> throw IllegalArgumentException("Schema entry has no verified wire layout: " + key)
                else -> throw IllegalArgumentException("Unsupported .flo schema kind: " + kindName)
            }
            val opsJson = record.optJSONArray("ops") ?: JSONArray()
            require(opsJson.length() <= MAX_OPS_PER_ENTRY) {
                "Schema entry exceeds the operation limit: " + key
            }
            val operations = ArrayList<FloWireOp>(opsJson.length())
            for (index in 0 until opsJson.length()) {
                val op = opsJson.optJSONObject(index)
                    ?: throw IllegalArgumentException("Invalid schema operation at index " + index)
                val field = op.optString("f")
                require(field.isNotBlank()) { "Schema operation has no field name." }
                val wireKind = parseWireKind(op.optString("op"))
                val minVersion = op.optInt("min", 0)
                val maxVersion = op.optInt("max", Int.MAX_VALUE)
                require(minVersion >= 0 && maxVersion >= minVersion) {
                    "Invalid version gates for schema field: " + field
                }
                val legacyPair = if (op.has("legacy2")) op.optInt("legacy2") else null
                if (legacyPair != null) require(legacyPair >= 0) { "Invalid legacy varargs version." }
                operations += FloWireOp(field, wireKind, minVersion, maxVersion, legacyPair)
            }
            val builtin = record.optString("builtin").takeIf { it.isNotBlank() }
            if (kind == FloWireSchemaEntry.Kind.BUILTIN) {
                require(builtin != null) { "Builtin schema entry has no handler name: " + key }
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
