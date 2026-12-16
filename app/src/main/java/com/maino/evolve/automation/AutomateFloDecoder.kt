package com.maino.evolve.automation

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Independent, deliberately bounded reader for a verified subset of the
 * LlamaLab Automate .flo wire format. Unknown block types are rejected so
 * callers can preserve the original attachment instead of guessing fields.
 *
 * Initial block coverage: FlowBeginning (1072), AppKill (1221), Delay (1046),
 * plus StringExpr (106), VariableExpr (102), DoubleExpr (104) and Boolean (1).
 * This is not yet a claim of full .flo compatibility.
 */
object AutomateFloDecoder {
    private const val MAGIC = 0x4C41466C
    private const val MAX_BLOCKS = 250
    private const val MAX_OBJECTS = 2_000
    private const val MAX_STRING_BYTES = 1_000_000
    private const val MAX_DEPTH = 512

    fun decode(bytes: ByteArray, flowName: String = "Imported Automate flow"): AutomationFlow {
        require(bytes.size in 1..(5 * 1024 * 1024)) { ".flo file size is outside the supported 1–5 MB range." }
        val reader = Reader(bytes)
        val header = reader.readHeader()
        require(header.topLevelObjectCount in 1..MAX_BLOCKS) {
            "This .flo flow exceeds the current 250-block import limit."
        }
        repeat(header.topLevelObjectCount) { reader.readObject(0) }
        require(reader.remaining() == 0) { "Unexpected trailing bytes after the .flo object table." }

        val blocks = reader.seen.filter { it.statementId != null }
        require(blocks.isNotEmpty()) { "The .flo file contains no supported statement blocks." }
        require(blocks.count { it.typeId == FLOW_BEGINNING } == 1) {
            "A decoded .flo flow must contain exactly one FlowBeginning block."
        }
        val statementIds = blocks.map { it.statementId!! }
        require(statementIds.distinct().size == statementIds.size) { "Duplicate Automate statement IDs were found." }

        val ids = blocks.associateWith { "flo-" + it.statementId.toString() }
        val nodes = blocks.map { block ->
            when (block.typeId) {
                FLOW_BEGINNING -> AutomationNode(
                    id = ids.getValue(block),
                    type = AutomationBlockType.TRIGGER,
                    title = block.title?.takeIf { it.isNotBlank() } ?: "Automate flow beginning",
                    config = mapOf("event" to "MANUAL", "sourceBlockTypeId" to FLOW_BEGINNING.toString())
                )
                APP_KILL -> AutomationNode(
                    id = ids.getValue(block),
                    type = AutomationBlockType.APP_KILL,
                    title = "Stop app" + (block.packageName?.let { ": " + it } ?: ""),
                    config = mapOf(
                        "packageName" to block.packageName.orEmpty(),
                        "sourceBlockTypeId" to APP_KILL.toString()
                    )
                )
                DELAY -> {
                    val millis = ((block.seconds ?: error("Delay block has no decoded duration.")) * 1_000.0)
                    require(millis.isFinite() && millis in 0.0..86_400_000.0) {
                        "Delay duration is outside the supported 0–24 hour range."
                    }
                    AutomationNode(
                        id = ids.getValue(block),
                        type = AutomationBlockType.WAIT,
                        title = "Delay " + (block.seconds ?: 0.0) + " seconds",
                        config = mapOf(
                            "durationMs" to millis.toLong().toString(),
                            "sourceBlockTypeId" to DELAY.toString()
                        )
                    )
                }
                else -> error("Unsupported Automate statement block type ID " + block.typeId + ".")
            }
        }
        val connections = blocks.mapNotNull { block ->
            val next = block.next ?: return@mapNotNull null
            val from = ids[block] ?: error("Source block was not indexed.")
            val to = ids[next] ?: error("A statement connection targets an unsupported or missing block.")
            AutomationConnection(fromNodeId = from, fromPort = "NEXT", toNodeId = to)
        }
        return AutomationFlow(
            name = flowName.ifBlank { "Imported Automate flow" }.take(80),
            nodes = nodes,
            connections = connections,
            sourceFormat = "LLAMALAB_FLO_PARTIAL",
            sourceVersion = header.version.toString()
        )
    }

    private class FloObject(val typeId: Int) {
        var statementId: Long? = null
        var cellX: Long? = null
        var cellY: Long? = null
        var next: FloObject? = null
        var title: String? = null
        var packageName: String? = null
        var seconds: Double? = null
        var stringValue: String? = null
        var doubleValue: Double? = null
        var booleanValue: Boolean? = null
    }

    private class Reader(bytes: ByteArray) {
        private val input = DataInputStream(ByteArrayInputStream(bytes))
        val seen = mutableListOf<FloObject>()

        fun remaining(): Int = input.available()

        fun readHeader(): AutomateFloHeader {
            require(input.readInt() == MAGIC) { "Invalid Automate .flo signature." }
            val version = input.readUnsignedShort()
            val nextId = readSignedVarInt()
            val count = readUnsignedVarInt()
            require(count in 1L..MAX_BLOCKS.toLong()) { "Invalid Automate top-level block count." }
            return AutomateFloHeader(version, nextId, count.toInt())
        }

        fun readObject(depth: Int): FloObject? {
            require(depth <= MAX_DEPTH) { "Automate object nesting exceeds the safety limit." }
            val encodedType = readSignedVarInt()
            if (encodedType == 0L) return null
            if (encodedType < 0L) {
                require(encodedType != Long.MIN_VALUE) { "Invalid Automate object back-reference." }
                val index = (-encodedType - 1L).toInt()
                return seen.getOrNull(index)
                    ?: throw IllegalArgumentException("Invalid Automate object back-reference index " + index + ".")
            }
            require(encodedType <= Int.MAX_VALUE.toLong()) { "Automate block type ID is out of range." }
            require(seen.size < MAX_OBJECTS) { "Automate object table exceeds the safety limit." }
            val obj = FloObject(encodedType.toInt())
            seen += obj
            when (obj.typeId) {
                FLOW_BEGINNING -> {
                    readStatementHeader(obj)
                    obj.next = readObject(depth + 1)
                    obj.title = readModifiedUtf()
                    obj.booleanValue = readBooleanByte()
                    readBooleanByte() // parallel
                    readObject(depth + 1) // optional variable payload
                    readObject(depth + 1) // optional fiber URI
                }
                APP_KILL -> {
                    readStatementHeader(obj)
                    obj.next = readObject(depth + 1)
                    obj.packageName = readObject(depth + 1)?.stringValue
                    require(!obj.packageName.isNullOrBlank()) { "Automate Stop app block has no package name." }
                }
                DELAY -> {
                    readStatementHeader(obj)
                    obj.next = readObject(depth + 1)
                    readObject(depth + 1) // optional continuity
                    readObject(depth + 1) // optional wakeup boolean
                    obj.seconds = readObject(depth + 1)?.doubleValue
                    require(obj.seconds != null) { "Automate Delay block has an unsupported duration expression." }
                }
                STRING_EXPR, VARIABLE_EXPR -> obj.stringValue = readModifiedUtf()
                DOUBLE_EXPR -> obj.doubleValue = readDouble()
                BOOLEAN_OBJECT -> obj.booleanValue = readBooleanByte()
                else -> throw IllegalArgumentException(
                    "Unsupported Automate block/object type ID " + obj.typeId +
                        "; its binary field layout is not assumed."
                )
            }
            return obj
        }

        private fun readStatementHeader(obj: FloObject) {
            obj.statementId = readSignedVarInt()
            obj.cellX = readSignedVarInt()
            obj.cellY = readSignedVarInt()
        }

        private fun readBooleanByte(): Boolean {
            val value = input.readUnsignedByte()
            require(value == 0 || value == 1) { "Invalid Automate boolean value." }
            return value == 1
        }

        private fun readDouble(): Double =
            ByteBuffer.wrap(readBytes(8)).order(ByteOrder.BIG_ENDIAN).double

        private fun readModifiedUtf(): String {
            val length = readUnsignedVarInt()
            require(length <= MAX_STRING_BYTES.toLong() && length <= input.available().toLong()) {
                "Automate string length is invalid or exceeds the file boundary."
            }
            val bytes = readBytes(length.toInt())
            val chars = CharArray(bytes.size)
            var source = 0
            var target = 0
            while (source < bytes.size) {
                val first = bytes[source].toInt() and 0xFF
                when {
                    first in 0x01..0x7F -> {
                        chars[target++] = first.toChar()
                        source++
                    }
                    first and 0xE0 == 0xC0 -> {
                        require(source + 1 < bytes.size) { "Truncated modified UTF-8 sequence." }
                        val second = bytes[source + 1].toInt() and 0xFF
                        require(second and 0xC0 == 0x80) { "Invalid modified UTF-8 continuation byte." }
                        chars[target++] = (((first and 0x1F) shl 6) or (second and 0x3F)).toChar()
                        source += 2
                    }
                    first and 0xF0 == 0xE0 -> {
                        require(source + 2 < bytes.size) { "Truncated modified UTF-8 sequence." }
                        val second = bytes[source + 1].toInt() and 0xFF
                        val third = bytes[source + 2].toInt() and 0xFF
                        require(second and 0xC0 == 0x80 && third and 0xC0 == 0x80) {
                            "Invalid modified UTF-8 continuation byte."
                        }
                        chars[target++] = (((first and 0x0F) shl 12) or
                            ((second and 0x3F) shl 6) or (third and 0x3F)).toChar()
                        source += 3
                    }
                    else -> throw IllegalArgumentException("Invalid modified UTF-8 leading byte.")
                }
            }
            return String(chars, 0, target)
        }

        private fun readBytes(count: Int): ByteArray {
            require(count >= 0 && count <= input.available()) { "Truncated Automate .flo payload." }
            return ByteArray(count).also { input.readFully(it) }
        }

        private fun readSignedVarInt(): Long {
            val value = readUnsignedVarInt()
            return (value ushr 1) xor -(value and 1L)
        }

        private fun readUnsignedVarInt(): Long {
            var result = 0L
            var shift = 0
            repeat(10) { index ->
                val value = input.readUnsignedByte()
                if (index == 9) require(value and 0xFE == 0) {
                    "Automate variable-length integer exceeds 64 bits."
                }
                result = result or ((value and 0x7F).toLong() shl shift)
                if (value and 0x80 == 0) return result
                shift += 7
            }
            throw IllegalArgumentException("Malformed Automate variable-length integer.")
        }
    }

    private const val FLOW_BEGINNING = 1072
    private const val APP_KILL = 1221
    private const val DELAY = 1046
    private const val STRING_EXPR = 106
    private const val VARIABLE_EXPR = 102
    private const val DOUBLE_EXPR = 104
    private const val BOOLEAN_OBJECT = 1
}
