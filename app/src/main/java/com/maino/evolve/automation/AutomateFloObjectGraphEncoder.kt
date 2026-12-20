package com.maino.evolve.automation

import java.util.IdentityHashMap

/**
 * Schema-driven counterpart to AutomateFloObjectGraphDecoder.
 *
 * Object identity and explicit decoded back-references are preserved in stream
 * order. This encoder must be validated against real .flo fixtures before
 * production import/export is enabled.
 */
internal class AutomateFloObjectGraphEncoder(
    private val schema: FloWireSchema,
    private val maxObjects: Int = 100_000,
    private val maxCollectionItems: Int = 100_000,
    private val maxOutputBytes: Int = 5 * 1024 * 1024
) {
    private lateinit var writer: FloBinaryWriter
    private val seen = IdentityHashMap<FloObjectNode, Int>()
    private val emitted = ArrayList<FloObjectNode>()
    private var version = 0
    private var variableLengthUtf = false

    fun encode(flow: FloDecodedFlow): ByteArray {
        require(flow.formatVersion in 0..0xffff) { "Automate .flo format version is out of range." }
        require(flow.statements.isNotEmpty() && flow.statements.size <= maxCollectionItems) {
            "Automate .flo top-level statement count is invalid."
        }
        writer = FloBinaryWriter()
        seen.clear()
        emitted.clear()
        version = flow.formatVersion
        variableLengthUtf = version >= VARLEN_UTF_SINCE

        writer.writeI32(MAGIC)
        writer.writeU16(version)
        writer.writeSVar64(flow.nextStatementId)
        writer.writeUVarInt(flow.statements.size)
        flow.statements.forEach(::writeObject)
        val result = writer.toByteArray()
        require(result.size <= maxOutputBytes) { "Encoded Automate .flo file exceeds the output limit." }
        return result
    }

    private fun writeObject(value: Any?) {
        when (value) {
            null -> writer.writeSVar32(0)
            is FloBackReference -> {
                require(value.objectIndex in emitted.indices) {
                    "Cannot encode forward or dangling .flo back-reference #${value.objectIndex}."
                }
                writer.writeSVar32(-value.objectIndex - 1)
            }
            is FloObjectNode -> {
                val prior = seen[value]
                if (prior != null) {
                    writer.writeSVar32(-prior - 1)
                    return
                }
                require(emitted.size < maxObjects) { ".flo object graph exceeds the encoder object limit." }
                require(value.typeId > 0) { "Automate .flo object type ID must be positive." }
                val entry = schema.entries[value.typeId]
                    ?: throw IllegalArgumentException("Unknown Automate .flo object type ID ${value.typeId}.")
                val index = emitted.size
                seen[value] = index
                emitted += value
                writer.writeSVar32(value.typeId)
                when (entry.kind) {
                    FloWireSchemaEntry.Kind.STRUCT -> {
                        entry.operations.forEach { op ->
                            if (op.minVersion <= version && version <= op.maxVersion) {
                                writeValue(op, value.fields[op.field])
                            }
                        }
                    }
                    FloWireSchemaEntry.Kind.SINGLETON -> Unit
                    FloWireSchemaEntry.Kind.OBJECT_ARRAY ->
                        writeObjectList(value.fields["items"] as? List<*> ?: emptyList<Any?>())
                    FloWireSchemaEntry.Kind.PRIMITIVE -> writePrimitive(entry.className, value.fields["value"])
                    FloWireSchemaEntry.Kind.BUILTIN ->
                        writeBuiltin(entry.builtin ?: error("Builtin type ${value.typeId} has no handler name."), value)
                }
            }
            else -> throw IllegalArgumentException("Unsupported .flo graph value: ${value::class.java.simpleName}.")
        }
    }

    private fun writeValue(op: FloWireOp, value: Any?) {
        when (op.kind) {
            FloWireOp.Kind.OBJECT -> writeObject(value)
            FloWireOp.Kind.SVAR32 -> writer.writeSVar32(number(value).toInt())
            FloWireOp.Kind.SVAR64 -> writer.writeSVar64(long(value))
            FloWireOp.Kind.UVAR32 -> writer.writeUVarInt(number(value).toInt())
            FloWireOp.Kind.UTF -> writer.writeModifiedUtf8(value as? String, variableLengthUtf)
            FloWireOp.Kind.UTF_NULL -> writer.writeModifiedUtf8(value as? String, variableLengthUtf)
            FloWireOp.Kind.F32 -> writer.writeF32(number(value).toFloat())
            FloWireOp.Kind.F64 -> writer.writeF64(number(value).toDouble())
            FloWireOp.Kind.I16 -> writer.writeI16(number(value).toInt().toShort())
            FloWireOp.Kind.I32 -> writer.writeI32(number(value).toInt())
            FloWireOp.Kind.I64 -> writer.writeI64(long(value))
            FloWireOp.Kind.U8 -> writer.writeU8(number(value).toInt())
            FloWireOp.Kind.PARCEL -> {
                val parcel = value as? FloParcel ?: FloParcel("")
                val bytes = fromHex(parcel.hex)
                writer.writeUVarInt(bytes.size)
                writer.writeBytes(bytes)
            }
            FloWireOp.Kind.CONVTYPE ->
                writer.writeSVar32((value as? FloConversionType)?.value ?: number(value).toInt())
            FloWireOp.Kind.OBJECT_ARRAY ->
                writeObjectList(value as? List<*> ?: emptyList<Any?>())
            FloWireOp.Kind.VARARGS -> {
                if (op.legacyPairBefore != null && version < op.legacyPairBefore) {
                    val pair = value as? FloLegacyVarargsPair
                        ?: throw IllegalArgumentException("Legacy .flo varargs field requires a pair.")
                    writeObject(pair.first)
                    writeObject(pair.second)
                } else {
                    writeObjectList(value as? List<*> ?: emptyList<Any?>())
                }
            }
            FloWireOp.Kind.KEY_VALUE_PAIRS -> {
                val pairs = (value as? FloKeyValuePairs)?.values ?: emptyList()
                checkCollectionSize(pairs.size)
                writer.writeUVarInt(pairs.size)
                pairs.forEach { (key, item, conversion) ->
                    writeObject(key)
                    writeObject(item)
                    writer.writeSVar32(conversion)
                }
            }
        }
    }

    private fun writeObjectList(values: List<*>) {
        checkCollectionSize(values.size)
        writer.writeUVarInt(values.size)
        values.forEach(::writeObject)
    }

    private fun writePrimitive(className: String, value: Any?) {
        when (className) {
            "java.lang.Boolean", "java.lang.Byte" -> writer.writeU8(number(value).toInt())
            "java.lang.Character", "java.lang.Short" -> writer.writeI16(number(value).toInt().toShort())
            "java.lang.Double" -> writer.writeF64(number(value).toDouble())
            "java.lang.Float" -> writer.writeF32(number(value).toFloat())
            "java.lang.Integer" -> writer.writeSVar32(number(value).toInt())
            "java.lang.Long" -> writer.writeSVar64(long(value))
            "java.lang.String" -> writer.writeModifiedUtf8(value as? String, variableLengthUtf)
            "I3.b" -> writeBigInteger(value as? Map<*, *> ?: emptyMap<Any, Any>())
            "boolean[]", "byte[]" -> writeNumberList(value, ::writeU8)
            "char[]", "short[]" -> writeNumberList(value) { writer.writeI16(it.toInt().toShort()) }
            "double[]" -> writeNumberList(value) { writer.writeF64(it.toDouble()) }
            "float[]" -> writeNumberList(value) { writer.writeF32(it.toFloat()) }
            "int[]" -> writeNumberList(value) { writer.writeSVar32(it.toInt()) }
            "long[]" -> writeNumberList(value) { writer.writeSVar64(it.toLong()) }
            else -> throw IllegalArgumentException("Unsupported Automate .flo primitive '$className'.")
        }
    }

    private fun writeNumberList(value: Any?, emit: (Number) -> Unit) {
        val values = value as? List<*> ?: emptyList<Any?>()
        checkCollectionSize(values.size)
        writer.writeUVarInt(values.size)
        values.forEach { emit(number(it)) }
    }

    private fun writeU8(value: Number) = writer.writeU8(value.toInt())

    private fun writeBigInteger(value: Map<*, *>) {
        val signWords = number(value["signWords"]).toInt()
        val words = value["words"] as? List<*> ?: emptyList<Any?>()
        require(kotlin.math.abs(signWords.toLong()) == words.size.toLong()) {
            "Automate .flo big integer sign/word count mismatch."
        }
        checkCollectionSize(words.size)
        writer.writeSVar32(signWords)
        words.forEach { writer.writeI32(number(it).toInt()) }
    }

    private fun writeBuiltin(name: String, node: FloObjectNode) {
        val fields = node.fields
        when (name) {
            "array", "list_expr" ->
                writeObjectList(fields["items"] as? List<*> ?: emptyList<Any?>())
            "dict" -> {
                val items = fields["items"] as? List<*> ?: emptyList<Any?>()
                checkCollectionSize(items.size)
                writer.writeUVarInt(items.size)
                items.forEach { item ->
                    val triple = item as? Triple<*, *, *>
                        ?: throw IllegalArgumentException("Malformed .flo dictionary entry.")
                    writer.writeModifiedUtf8(triple.first as? String, variableLengthUtf)
                    writeObject(triple.second)
                    writer.writeSVar32(number(triple.third).toInt())
                }
            }
            "bigint", "bigint_literal" -> writeBigInteger(fields)
            "interp_string" -> {
                val strings = fields["strings"] as? List<*> ?: emptyList<Any?>()
                val expressions = fields["expressions"] as? List<*> ?: emptyList<Any?>()
                checkCollectionSize(strings.size)
                require(expressions.size == (strings.size - 1).coerceAtLeast(0)) {
                    "Automate .flo interpolated string has mismatched chunks and expressions."
                }
                writer.writeUVarInt(strings.size)
                strings.forEach { writer.writeModifiedUtf8(it as? String, variableLengthUtf) }
                writeObjectList(expressions)
                val flags = fromHex(fields["flags"] as? String ?: "")
                val expected = ((strings.size - 1).coerceAtLeast(0) / 8) + 1
                require(flags.size == expected) { "Automate .flo interpolated string flags have an invalid length." }
                writer.writeBytes(flags)
            }
            "samples_u8" -> {
                val dimensions = number(fields["dimensions"]).toInt()
                val size = number(fields["size"]).toInt()
                val data = fromHex(fields["data"] as? String ?: "")
                require(dimensions >= 0 && size >= 0 && dimensions.toLong() * size == data.size.toLong()) {
                    "Automate .flo byte sample dimensions do not match payload length."
                }
                writer.writeUVarInt(dimensions)
                writer.writeUVarInt(size)
                writer.writeBytes(data)
            }
            "samples_f32" -> {
                val dimensions = number(fields["dimensions"]).toInt()
                val size = number(fields["size"]).toInt()
                val data = fields["data"] as? List<*> ?: emptyList<Any?>()
                require(dimensions >= 0 && size >= 0 && dimensions.toLong() * size == data.size.toLong()) {
                    "Automate .flo float sample dimensions do not match payload length."
                }
                writer.writeUVarInt(dimensions)
                writer.writeUVarInt(size)
                data.forEach { writer.writeF32(number(it).toFloat()) }
            }
            "PLUGIN_DECISION", "PLUGIN_ACTION", "PLUGIN_ACTION_CONTINUITY" ->
                writePluginPayload(name, fields)
            "STMT_X" -> {
                writer.writeSVar64(long(fields["statementId"]))
                val count = number(fields["count"]).toInt()
                require(count >= 0) { "Invalid Automate .flo STMT_X count." }
                writer.writeUVarInt(count)
                if (count > 0) {
                    val intents = fromHex(fields["intents"] as? String ?: "")
                    val bundles = fromHex(fields["bundles"] as? String ?: "")
                    writer.writeUVarInt(intents.size)
                    writer.writeBytes(intents)
                    writer.writeUVarInt(bundles.size)
                    writer.writeBytes(bundles)
                }
            }
            else -> throw IllegalArgumentException("Unsupported Automate .flo builtin '$name'.")
        }
    }

    private fun writePluginPayload(name: String, fields: Map<String, Any?>) {
        writer.writeSVar64(long(fields["statementId"]))
        writer.writeSVar32(number(fields["x"]).toInt())
        writer.writeSVar32(number(fields["y"]).toInt())
        if (name == "PLUGIN_DECISION") {
            writeObject(fields["onPositive"])
            writeObject(fields["onNegative"])
            writeObject(fields["continuity"])
        } else {
            writeObject(fields["onComplete"])
            if (name == "PLUGIN_ACTION_CONTINUITY") writeObject(fields["continuity"])
        }
        writer.writeModifiedUtf8(fields["package"] as? String, variableLengthUtf)
        writer.writeModifiedUtf8(fields["pluginClass"] as? String, variableLengthUtf)
        val bundle = fromHex(fields["bundle"] as? String ?: "")
        writer.writeUVarInt(bundle.size)
        writer.writeBytes(bundle)
        writer.writeModifiedUtf8(fields["blurb"] as? String, variableLengthUtf)
        val names = fields["variableNames"] as? List<*> ?: emptyList<Any?>()
        checkCollectionSize(names.size)
        writer.writeUVarInt(names.size)
        names.forEach { writer.writeModifiedUtf8(it as? String, variableLengthUtf) }
        val bindings = fields["bindings"] as? List<*> ?: emptyList<Any?>()
        checkCollectionSize(bindings.size)
        writer.writeUVarInt(bindings.size)
        bindings.forEach { binding ->
            val pair = binding as? Pair<*, *>
                ?: throw IllegalArgumentException("Malformed Automate plug-in binding.")
            writer.writeModifiedUtf8(pair.first as? String, variableLengthUtf)
            writeObject(pair.second)
        }
        writer.writeU8(number(fields["immediate"]).toInt())
    }

    private fun checkCollectionSize(size: Int) {
        require(size in 0..maxCollectionItems) { ".flo collection exceeds the encoder item limit." }
    }

    private fun number(value: Any?): Number = value as? Number
        ?: throw IllegalArgumentException("Expected a numeric Automate .flo field.")

    private fun long(value: Any?): Long = when (value) {
        is Long -> value
        is Number -> value.toLong()
        else -> throw IllegalArgumentException("Expected a 64-bit numeric Automate .flo field.")
    }

    private fun fromHex(hex: String): ByteArray {
        require(hex.length % 2 == 0 && hex.all { it in "0123456789abcdefABCDEF" }) {
            "Invalid hexadecimal Automate .flo payload."
        }
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    companion object {
        private const val MAGIC = 0x4c41466c
        private const val VARLEN_UTF_SINCE = 35
    }
}
