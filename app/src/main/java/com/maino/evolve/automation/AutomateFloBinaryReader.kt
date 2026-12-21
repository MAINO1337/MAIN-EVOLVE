package com.maino.evolve.automation

import java.io.EOFException
import java.nio.charset.StandardCharsets
import java.util.IdentityHashMap

/**
 * Bounded reader for the documented Automate object envelope and a deliberately
 * small, verified block registry. Unknown serializers stop decoding safely;
 * callers must retain the original bytes rather than guessing their layout.
 *
 * Wire-format research reference: stevendejongnl/automate-flo (format.py and
 * per-block field notes), reverse-engineered against Automate 1.53.2.
 * This Kotlin implementation is independently written and does not embed
 * that repository's Python source or decompiled Automate code.
 */
data class AutomateFloBlockSummary(
    val statementId: Long,
    val typeId: Int,
    val typeName: String,
    val cellX: Long,
    val cellY: Long,
    val fields: Map<String, String>,
    val connections: Map<String, Long>
)

data class AutomateFloParseResult(
    val header: AutomateFloHeader,
    val blocks: List<AutomateFloBlockSummary>,
    val complete: Boolean,
    val unsupportedTypeId: Long? = null,
    val failureOffset: Int? = null,
    val trailingBytes: Int = 0
)

class AutomateFloUnsupportedTypeException(
    val typeId: Long,
    val byteOffset: Int,
    val decodedBlocks: List<AutomateFloBlockSummary>
) : IllegalArgumentException("Unsupported Automate object type " + typeId + " at byte " + byteOffset + ".")

class AutomateFloUnsupportedVersionException(val version: Int, val byteOffset: Int) :
    IllegalArgumentException("Automate .flo format version " + version + " is not verified for decoding.")

object AutomateFloBinaryReader {
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024
    private const val MAX_OBJECTS = 10_000
    private const val MAX_DEPTH = 256
    private const val MAX_STRING_BYTES = 1_048_576

    private data class FloObject(
        val typeId: Int,
        val fields: LinkedHashMap<String, FloValue> = linkedMapOf(),
        var statementId: Long? = null,
        var cellX: Long? = null,
        var cellY: Long? = null
    )

    private sealed interface FloValue {
        data object NullValue : FloValue
        data class ObjectValue(val value: FloObject) : FloValue
    }

    private class Cursor(private val bytes: ByteArray) {
        var position: Int = 0
            private set

        val remaining: Int get() = bytes.size - position

        fun readByte(): Int {
            if (position >= bytes.size) throw EOFException("Unexpected end of .flo data at byte " + position + ".")
            return bytes[position++].toInt() and 0xFF
        }

        fun readBytes(count: Int): ByteArray {
            require(count >= 0 && count <= remaining) { "Invalid .flo byte range at byte " + position + "." }
            val result = bytes.copyOfRange(position, position + count)
            position += count
            return result
        }

        fun readInt32(): Int {
            val b0 = readByte()
            val b1 = readByte()
            val b2 = readByte()
            val b3 = readByte()
            return (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }

        fun readUnsignedShort(): Int = (readByte() shl 8) or readByte()

        fun readLong(): Long {
            var result = 0L
            repeat(8) { result = (result shl 8) or readByte().toLong() }
            return result
        }

        fun readUnsignedVarInt(): Long {
            var result = 0L
            for (index in 0 until 10) {
                val next = readByte()
                if (index == 9 && next !in 0..1) {
                    throw IllegalArgumentException("Automate .flo variable-length integer exceeds 64 bits.")
                }
                result = result or ((next and 0x7F).toLong() shl (index * 7))
                if ((next and 0x80) == 0) return result
            }
            throw IllegalArgumentException("Malformed Automate .flo variable-length integer.")
        }

        fun readSignedVarInt(): Long {
            val value = readUnsignedVarInt()
            return (value ushr 1) xor -(value and 1L)
        }

        fun readUtf(): String {
            val length = readUnsignedVarInt()
            require(length in 0..MAX_STRING_BYTES.toLong()) { "Automate .flo string length is outside the supported limit." }
            return String(readBytes(length.toInt()), StandardCharsets.UTF_8)
        }
    }

    private class Parser(private val bytes: ByteArray) {
        private val cursor = Cursor(bytes)
        private val seen = ArrayList<FloObject>()
        private val completedObjectIndexes = HashSet<Int>()
        private val scalarValues = IdentityHashMap<FloObject, String>()
        private var version = 0
        private val blockTypeNames = mapOf(
            1072 to "Flow beginning",
            1221 to "Kill app",
            1046 to "Delay",
            1146 to "Wi-Fi network connected?",
            1201 to "Car mode enabled?",
            1120 to "Show toast",
            1012 to "Assign variable",
            1021 to "Battery level",
            1147 to "Wi-Fi enabled?",
            1149 to "Set Wi-Fi state",
            1155 to "Bluetooth enabled?",
            1114 to "Set screen brightness",
            1093 to "Append to log"
        )

        fun parse(): AutomateFloParseResult {
            require(bytes.size in 8..MAX_FILE_BYTES) { "Automate .flo file size is outside the supported limit." }
            require(cursor.readInt32() == 0x4C41466C) { "Invalid Automate .flo signature." }
            version = cursor.readUnsignedShort()
            require(version in 1..10_000) { "Unsupported Automate .flo version value." }
            if (version != 114) throw AutomateFloUnsupportedVersionException(version, cursor.position - 2)
            val nextId = cursor.readSignedVarInt()
            val rootCount = cursor.readUnsignedVarInt()
            require(rootCount in 1..MAX_OBJECTS.toLong()) { "Automate .flo declares an invalid top-level object count." }
            val header = AutomateFloHeader(version, nextId, rootCount.toInt())
            try {
                repeat(rootCount.toInt()) { readObject(0) }
            } catch (unsupported: UnsupportedObject) {
                throw AutomateFloUnsupportedTypeException(
                    unsupported.typeId,
                    unsupported.offset,
                    summaries()
                )
            }
            val trailing = cursor.remaining
            return AutomateFloParseResult(header, summaries(), trailing == 0, trailingBytes = trailing)
        }

        private data class UnsupportedObject(val typeId: Long, val offset: Int) : RuntimeException()

        private fun readObject(depth: Int): FloValue {
            require(depth <= MAX_DEPTH) { "Automate .flo object nesting exceeds the safety limit." }
            val offset = cursor.position
            val typeId = cursor.readSignedVarInt()
            if (typeId == 0L) return FloValue.NullValue
            if (typeId < 0L) {
                require(typeId != Long.MIN_VALUE) { "Invalid Automate .flo object back-reference." }
                val index = -typeId - 1
                require(index in 0 until seen.size.toLong() && index.toInt() in completedObjectIndexes) {
                    "Automate .flo back-reference does not target a previously completed object."
                }
                return FloValue.ObjectValue(seen[index.toInt()])
            }
            if (seen.size >= MAX_OBJECTS) throw IllegalArgumentException("Automate .flo object count exceeds the safety limit.")
            val intType = typeId.takeIf { it <= Int.MAX_VALUE }?.toInt()
                ?: throw UnsupportedObject(typeId, offset)
            val obj = FloObject(intType)
            val objectIndex = seen.size
            seen += obj
            when (intType) {
                1 -> obj.fields["value"] = scalar(cursor.readByte().let {
                    require(it == 0 || it == 1) { "Invalid boxed Boolean in Automate .flo." }
                    if (it == 1) "true" else "false"
                })
                102 -> obj.fields["name"] = scalar(cursor.readUtf())
                104 -> obj.fields["value"] = scalar(java.lang.Double.longBitsToDouble(cursor.readLong()).toString())
                106 -> obj.fields["value"] = scalar(cursor.readUtf())
                1072 -> readFlowBeginning(obj, depth)
                1221 -> {
                    readActionBase(obj, depth)
                    obj.fields["packageName"] = readObject(depth + 1)
                }
                1046 -> {
                    readIntermittentActionBase(obj, depth)
                    obj.fields["wakeup"] = readObject(depth + 1)
                    obj.fields["durationSeconds"] = readObject(depth + 1)
                }
                1146 -> {
                    readDecisionBase(obj, depth)
                    obj.fields["continuity"] = readObject(depth + 1)
                    listOf("ssid", "bssid", "varConnectedSsid", "varConnectedBssid",
                        "varConnectedCapabilities", "varConnectedLinkSpeed",
                        "varConnectedFrequency", "varConnectedIpAddress").forEach { key ->
                        obj.fields[key] = readObject(depth + 1)
                    }
                }
                1201 -> {
                    readDecisionBase(obj, depth)
                    obj.fields["continuity"] = readObject(depth + 1)
                }
                1120 -> {
                    readIntermittentActionBase(obj, depth)
                    obj.fields["message"] = readObject(depth + 1)
                    obj.fields["duration"] = readObject(depth + 1)
                }
                1012 -> {
                    readActionBase(obj, depth)
                    obj.fields["value"] = readObject(depth + 1)
                    obj.fields["variable"] = readObject(depth + 1)
                }
                1021 -> {
                    readDecisionBase(obj, depth)
                    obj.fields["continuity"] = readObject(depth + 1)
                    obj.fields["minLevel"] = readObject(depth + 1)
                    obj.fields["maxLevel"] = readObject(depth + 1)
                    obj.fields["varLevel"] = readObject(depth + 1)
                }
                1147, 1155 -> {
                    readDecisionBase(obj, depth)
                    obj.fields["continuity"] = readObject(depth + 1)
                }
                1149 -> {
                    readActionBase(obj, depth)
                    obj.fields["state"] = readObject(depth + 1)
                }
                1114 -> {
                    readActionBase(obj, depth)
                    obj.fields["level"] = readObject(depth + 1)
                    obj.fields["scale"] = readObject(depth + 1)
                    obj.fields["auto"] = readObject(depth + 1)
                    obj.fields["adjustment"] = readObject(depth + 1)
                }
                1093 -> {
                    readActionBase(obj, depth)
                    obj.fields["message"] = readObject(depth + 1)
                    obj.fields["whenLogging"] = readObject(depth + 1)
                }
                else -> throw UnsupportedObject(typeId, offset)
            }
            completedObjectIndexes += objectIndex
            return FloValue.ObjectValue(obj)
        }

        private fun scalar(value: String): FloValue {
            val obj = FloObject(-1)
            scalarValues[obj] = value
            return FloValue.ObjectValue(obj)
        }

        private fun readStatementBase(obj: FloObject) {
            obj.statementId = cursor.readSignedVarInt()
            obj.cellX = cursor.readSignedVarInt()
            obj.cellY = cursor.readSignedVarInt()
        }

        private fun readActionBase(obj: FloObject, depth: Int) {
            readStatementBase(obj)
            obj.fields["onComplete"] = readObject(depth + 1)
        }

        private fun readIntermittentActionBase(obj: FloObject, depth: Int) {
            readActionBase(obj, depth)
            obj.fields["continuity"] = readObject(depth + 1)
        }

        private fun readDecisionBase(obj: FloObject, depth: Int) {
            readStatementBase(obj)
            obj.fields["onPositive"] = readObject(depth + 1)
            obj.fields["onNegative"] = readObject(depth + 1)
        }

        private fun readFlowBeginning(obj: FloObject, depth: Int) {
            readActionBase(obj, depth)
            obj.fields["title"] = scalar(cursor.readUtf())
            if (version >= 66) obj.fields["hidden"] = scalar((cursor.readByte() != 0).toString())
            obj.fields["parallel"] = scalar((cursor.readByte() != 0).toString())
            obj.fields["varPayload"] = readObject(depth + 1)
            if (version >= 43) obj.fields["varFiberUri"] = readObject(depth + 1)
        }

        private fun valueText(value: FloValue?): String = when (value) {
            null, FloValue.NullValue -> ""
            is FloValue.ObjectValue -> scalarValues[value.value]
                ?: value.value.fields["value"]?.let(::valueText)
                ?: value.value.fields["name"]?.let(::valueText)
                ?: value.value.statementId?.let { "statement:" + it }
                ?: "object:" + value.value.typeId
        }

        private fun summaries(): List<AutomateFloBlockSummary> = seen
            .filter { it.statementId != null && it.typeId in blockTypeNames.keys }
            .map { obj ->
                val links = linkedMapOf<String, Long>()
                listOf("onComplete", "onPositive", "onNegative").forEach { port ->
                    val target = (obj.fields[port] as? FloValue.ObjectValue)?.value?.statementId
                    if (target != null) links[port] = target
                }
                AutomateFloBlockSummary(
                    statementId = obj.statementId!!,
                    typeId = obj.typeId,
                    typeName = blockTypeNames.getValue(obj.typeId),
                    cellX = obj.cellX ?: 0L,
                    cellY = obj.cellY ?: 0L,
                    fields = obj.fields.filterKeys { it !in setOf("onComplete", "onPositive", "onNegative") }
                        .mapValues { valueText(it.value) },
                    connections = links
                )
            }
    }

    fun read(bytes: ByteArray): AutomateFloParseResult = Parser(bytes).parse()
}
