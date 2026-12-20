package com.maino.evolve.automation

/**
 * Version-aware schema-driven decoder for Automate's serialized object graph.
 *
 * The schema is deliberately injected: it must be generated from an authorized
 * Automate APK/decompilation and verified against real fixtures. No guessed
 * block registry or LlamaLab-derived metadata is bundled here.
 */
internal data class FloWireOp(
    val field: String,
    val kind: Kind,
    val minVersion: Int = 0,
    val maxVersion: Int = Int.MAX_VALUE,
    val legacyPairBefore: Int? = null,
    val cast: String? = null
) {
    enum class Kind {
        OBJECT, SVAR32, SVAR64, UVAR32, UTF, UTF_NULL,
        F32, F64, I16, I32, I64, U8,
        PARCEL, CONVTYPE, OBJECT_ARRAY, VARARGS, KEY_VALUE_PAIRS
    }
}

internal data class FloWireSchemaEntry(
    val typeId: Int,
    val className: String,
    val kind: Kind,
    val operations: List<FloWireOp> = emptyList(),
    val builtin: String? = null
) {
    enum class Kind { STRUCT, SINGLETON, OBJECT_ARRAY, PRIMITIVE, BUILTIN }
}

internal data class FloWireSchema(val entries: Map<Int, FloWireSchemaEntry>)

internal data class FloDecodedFlow(
    val formatVersion: Int,
    val nextStatementId: Long,
    val statements: List<Any?>,
    val decodedObjectCount: Int = 0,
    val objectTable: List<FloObjectNode> = emptyList()
)

/** Compact byte-offset trail used to diagnose schema drift and stream misalignment. */
internal data class FloDecodeTrailEntry(
    val typeId: Int,
    val className: String,
    val byteOffset: Int,
    val depth: Int
)

internal class FloDecodeException(
    message: String,
    val formatVersion: Int,
    val trail: List<FloDecodeTrailEntry>,
    cause: Throwable
) : IllegalArgumentException(message, cause)

internal data class FloObjectNode(
    val typeId: Int,
    val fields: LinkedHashMap<String, Any?> = linkedMapOf()
)

internal data class FloBackReference(val objectIndex: Int)
internal data class FloParcel(val hex: String)
internal data class FloConversionType(val value: Int)
internal data class FloKeyValuePairs(val values: List<Triple<Any?, Any?, Int>>)
internal data class FloLegacyVarargsPair(val first: Any?, val second: Any?)

/**
 * Decodes LAFl object graphs with strict bounds. It does not execute imported
 * flows and does not translate Automate blocks into MAINO actions.
 */
internal class AutomateFloObjectGraphDecoder(
    private val schema: FloWireSchema,
    private val maxInputBytes: Int = 5 * 1024 * 1024,
    private val maxObjects: Int = 100_000,
    private val maxCollectionItems: Int = 100_000,
    private val maxDepth: Int = 256,
    private val maxFieldBytes: Int = 5 * 1024 * 1024
) {
    private lateinit var reader: FloBinaryReader
    private val objects = ArrayList<FloObjectNode>()
    private val decodeTrail = ArrayDeque<FloDecodeTrailEntry>()
    private var version = 0
    private var variableLengthUtf = false
    private var depth = 0
    private var nextStatementId = 0L

    fun decode(bytes: ByteArray): FloDecodedFlow {
        require(bytes.size <= maxInputBytes) { "Automate .flo file exceeds the configured import limit." }
        reader = FloBinaryReader(bytes, maxFieldBytes)
        objects.clear()
        decodeTrail.clear()
        depth = 0
        version = 0
        try {
            require(reader.readI32() == MAGIC) { "Invalid Automate .flo signature." }
            version = reader.readU16()
            variableLengthUtf = version >= VARLEN_UTF_SINCE
            val nextId = reader.readSVar64()
            nextStatementId = nextId
            val statementCount = reader.readUVarInt(maxCollectionItems)
            require(statementCount > 0) { "Automate .flo file contains no top-level statements." }

            val statements = ArrayList<Any?>(statementCount)
            repeat(statementCount) { statements += readObject() }
            require(reader.remaining == 0) {
                "Automate .flo stream contains ${reader.remaining} trailing byte(s); refusing a potentially misaligned decode."
            }
            return FloDecodedFlow(version, nextId, statements, objects.size, objects.toList())
        } catch (failure: IllegalArgumentException) {
            if (failure is FloDecodeException) throw failure
            val trail = decodeTrail.toList()
            val context = trail.joinToString("\\n") {
                "  ${it.typeId} ${it.className} @${it.byteOffset} depth=${it.depth}"
            }
            val detail = failure.message ?: "Malformed Automate .flo stream."
            throw FloDecodeException(
                buildString {
                    append(detail)
                    append("\\nformat v")
                    append(version)
                    if (context.isNotEmpty()) {
                        append(", last objects read:\\n")
                        append(context)
                    } else {
                        append(", no object records decoded before failure.")
                    }
                },
                version,
                trail,
                failure
            )
        }
    }

    private fun readObject(): Any? {
        val objectOffset = reader.position
        val typeId = reader.readSVar32()
        if (typeId == 0) return null
        if (typeId < 0) {
            require(typeId != Int.MIN_VALUE) { "Invalid .flo object back-reference." }
            val index = -typeId - 1
            require(index in objects.indices) { "Dangling .flo object back-reference #$index." }
            return FloBackReference(index)
        }

        require(objects.size < maxObjects) { ".flo object graph exceeds the object limit." }
        val entry = schema.entries[typeId] ?: run {
            addTrail(FloDecodeTrailEntry(typeId, "<unknown>", objectOffset, depth))
            throw IllegalArgumentException("Unknown Automate .flo object type ID $typeId; schema update required.")
        }
        addTrail(FloDecodeTrailEntry(typeId, entry.className, objectOffset, depth))
        val node = FloObjectNode(typeId)
        objects += node

        depth++
        try {
            require(depth <= maxDepth) { ".flo object graph exceeds the nesting-depth limit." }
            when (entry.kind) {
                FloWireSchemaEntry.Kind.STRUCT -> {
                    entry.operations.forEach { op ->
                        if (op.minVersion <= version && version <= op.maxVersion) {
                            node.fields[op.field] = readValue(op)
                        }
                    }
                    validateStatementHeader(typeId, node)
                }
                FloWireSchemaEntry.Kind.SINGLETON -> Unit
                FloWireSchemaEntry.Kind.OBJECT_ARRAY ->
                    node.fields["items"] = readObjectList(readCount())
                FloWireSchemaEntry.Kind.PRIMITIVE ->
                    node.fields["value"] = readPrimitive(entry.className)
                FloWireSchemaEntry.Kind.BUILTIN ->
                    readBuiltin(entry.builtin ?: error("Builtin type $typeId has no builtin name."), node)
            }
        } finally {
            depth--
        }
        return node
    }

    private fun addTrail(entry: FloDecodeTrailEntry) {
        if (decodeTrail.size == MAX_TRAIL_ENTRIES) decodeTrail.removeFirst()
        decodeTrail.addLast(entry)
    }

    private fun readValue(op: FloWireOp): Any? = when (op.kind) {
        FloWireOp.Kind.OBJECT -> readObject()
        FloWireOp.Kind.SVAR32 -> reader.readSVar32()
        FloWireOp.Kind.SVAR64 -> reader.readSVar64()
        FloWireOp.Kind.UVAR32 -> reader.readUVarInt(maxCollectionItems)
        FloWireOp.Kind.UTF -> reader.readModifiedUtf8(variableLengthUtf)
        FloWireOp.Kind.UTF_NULL -> reader.readModifiedUtf8(variableLengthUtf).ifEmpty { null }
        FloWireOp.Kind.F32 -> reader.readF32()
        FloWireOp.Kind.F64 -> reader.readF64()
        FloWireOp.Kind.I16 -> reader.readI16()
        FloWireOp.Kind.I32 -> reader.readI32()
        FloWireOp.Kind.I64 -> reader.readI64()
        FloWireOp.Kind.U8 -> reader.readU8()
        FloWireOp.Kind.PARCEL -> FloParcel(readHex(reader.readBytes(readByteLength())))
        FloWireOp.Kind.CONVTYPE -> FloConversionType(reader.readSVar32())
        FloWireOp.Kind.OBJECT_ARRAY -> readObjectList(readCount())
        FloWireOp.Kind.VARARGS -> {
            if (op.legacyPairBefore != null && version < op.legacyPairBefore) {
                FloLegacyVarargsPair(readObject(), readObject())
            } else {
                readObjectList(readCount())
            }
        }
        FloWireOp.Kind.KEY_VALUE_PAIRS -> {
            val count = readCount()
            FloKeyValuePairs(List(count) {
                Triple(readObject(), readObject(), reader.readSVar32())
            })
        }
    }

    private fun readObjectList(count: Int): List<Any?> = List(count) { readObject() }

    private fun readCount(): Int = reader.readUVarInt(maxCollectionItems)

    private fun readByteLength(): Int = reader.readUVarInt(maxFieldBytes)

    private fun validateStatementHeader(typeId: Int, node: FloObjectNode) {
        if (typeId < FIRST_STATEMENT_TYPE) return
        val id = node.fields["_id"] as? Long ?: return
        val x = (node.fields["_x"] as? Number)?.toDouble() ?: return
        val y = (node.fields["_y"] as? Number)?.toDouble() ?: return
        require(id >= 0L && id <= nextStatementId && kotlin.math.abs(x) <= MAX_CELL && kotlin.math.abs(y) <= MAX_CELL) {
            "Implausible Automate block header for type $typeId (id=$id, cell=$x,$y, nextId=$nextStatementId); stream may be misaligned."
        }
    }

    private fun readPrimitive(className: String): Any? {
        return when (className) {
            "java.lang.Boolean", "java.lang.Byte" -> reader.readU8()
            "java.lang.Character", "java.lang.Short" -> reader.readI16()
            "java.lang.Double" -> reader.readF64()
            "java.lang.Float" -> reader.readF32()
            "java.lang.Integer" -> reader.readSVar32()
            "java.lang.Long" -> reader.readSVar64()
            "java.lang.String" -> reader.readModifiedUtf8(variableLengthUtf)
            "I3.b" -> readBigIntegerPayload()
            "boolean[]", "byte[]" -> List(readCount()) { reader.readU8() }
            "char[]", "short[]" -> List(readCount()) { reader.readI16() }
            "double[]" -> List(readCount()) { reader.readF64() }
            "float[]" -> List(readCount()) { reader.readF32() }
            "int[]" -> List(readCount()) { reader.readSVar32() }
            "long[]" -> List(readCount()) { reader.readSVar64() }
            else -> throw IllegalArgumentException("Unsupported Automate .flo primitive '$className'.")
        }
    }

    private fun readBigIntegerPayload(): Map<String, Any> = readBigIntegerFields()

    private fun readBigIntegerFields(): Map<String, Any> {
        val signWords = reader.readSVar32()
        val count = kotlin.math.abs(signWords.toLong())
        require(count <= maxCollectionItems.toLong()) { ".flo big integer exceeds the word limit." }
        return mapOf("signWords" to signWords, "words" to List(count.toInt()) { reader.readI32() })
    }

    private fun readBuiltin(name: String, node: FloObjectNode) {
        when (name) {
            "array", "list_expr" -> node.fields["items"] = readObjectList(readCount())
            "dict" -> {
                val count = readCount()
                node.fields["items"] = List(count) {
                    Triple(reader.readModifiedUtf8(variableLengthUtf), readObject(), reader.readSVar32())
                }
            }
            "bigint", "bigint_literal" -> node.fields.putAll(readBigIntegerFields())
            "interp_string" -> {
                val count = readCount()
                node.fields["strings"] = List(count) { reader.readModifiedUtf8(variableLengthUtf) }
                node.fields["expressions"] = readObjectList((count - 1).coerceAtLeast(0))
                val flagBytes = ((count - 1).coerceAtLeast(0) / 8) + 1
                node.fields["flags"] = readHex(reader.readBytes(flagBytes))
            }
            "samples_u8" -> {
                val dimensions = readCount()
                val sampleSize = readCount()
                val bytes = dimensions.toLong() * sampleSize.toLong()
                require(bytes <= maxFieldBytes) { ".flo sample payload exceeds the configured byte limit." }
                node.fields["dimensions"] = dimensions
                node.fields["size"] = sampleSize
                node.fields["data"] = readHex(reader.readBytes(bytes.toInt()))
            }
            "samples_f32" -> {
                val dimensions = readCount()
                val sampleSize = readCount()
                val count = dimensions.toLong() * sampleSize.toLong()
                require(count <= maxCollectionItems) { ".flo sample payload exceeds the configured item limit." }
                node.fields["dimensions"] = dimensions
                node.fields["size"] = sampleSize
                node.fields["data"] = List(count.toInt()) { reader.readF32() }
            }
            "PLUGIN_DECISION", "PLUGIN_ACTION", "PLUGIN_ACTION_CONTINUITY" -> readPluginPayload(name, node)
            "STMT_X" -> {
                node.fields["statementId"] = reader.readSVar64()
                val count = readCount()
                node.fields["count"] = count
                if (count > 0) {
                    node.fields["intents"] = readHex(reader.readBytes(readByteLength()))
                    node.fields["bundles"] = readHex(reader.readBytes(readByteLength()))
                }
            }
            else -> throw IllegalArgumentException("Unsupported Automate .flo builtin '$name'.")
        }
    }

    private fun readPluginPayload(name: String, node: FloObjectNode) {
        node.fields["statementId"] = reader.readSVar64()
        node.fields["x"] = reader.readSVar32()
        node.fields["y"] = reader.readSVar32()
        when (name) {
            "PLUGIN_DECISION" -> {
                node.fields["onPositive"] = readObject()
                node.fields["onNegative"] = readObject()
                node.fields["continuity"] = readObject()
            }
            else -> {
                node.fields["onComplete"] = readObject()
                if (name == "PLUGIN_ACTION_CONTINUITY") node.fields["continuity"] = readObject()
            }
        }
        node.fields["package"] = reader.readModifiedUtf8(variableLengthUtf)
        node.fields["pluginClass"] = reader.readModifiedUtf8(variableLengthUtf)
        node.fields["bundle"] = readHex(reader.readBytes(readByteLength()))
        node.fields["blurb"] = reader.readModifiedUtf8(variableLengthUtf)
        node.fields["variableNames"] = List(readCount()) { reader.readModifiedUtf8(variableLengthUtf) }
        node.fields["bindings"] = List(readCount()) {
            reader.readModifiedUtf8(variableLengthUtf) to readObject()
        }
        node.fields["immediate"] = reader.readU8()
    }

    private fun readHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }

    companion object {
        private const val MAGIC = 0x4c41466c
        private const val VARLEN_UTF_SINCE = 35
        private const val FIRST_STATEMENT_TYPE = 1000
        private const val MAX_CELL = 1_000_000.0
        private const val MAX_TRAIL_ENTRIES = 24
        private const val HEX = "0123456789abcdef"
    }
}
