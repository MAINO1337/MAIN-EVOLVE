package com.maino.evolve.automation

data class AutomateFloHeader(
    val version: Int,
    val nextStatementId: Long,
    val topLevelObjectCount: Int,
    /** Byte offset immediately after the complete variable-length header. */
    val payloadOffset: Int
)

/**
 * Reads only the stable outer header fields. The object payload remains opaque:
 * version-specific block serializers are intentionally handled elsewhere.
 */
object AutomateFloHeaderReader {
    private const val MAGIC = 0x4C41466C
    private const val FIXED_HEADER_BYTES = 6
    private const val MAX_OBJECTS = 10_000

    fun read(bytes: ByteArray): AutomateFloHeader {
        require(bytes.size >= FIXED_HEADER_BYTES + 2) {
            "File is too short to be an Automate .flo file."
        }

        val magic = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        require(magic == MAGIC) { "Invalid Automate .flo signature." }

        val version = ((bytes[4].toInt() and 0xFF) shl 8) or
            (bytes[5].toInt() and 0xFF)

        val (encodedNextId, afterNextId) = readUnsignedVarInt(bytes, FIXED_HEADER_BYTES)
        val nextId = decodeZigZag(encodedNextId)

        val (encodedCount, afterCount) = readUnsignedVarInt(bytes, afterNextId)
        require(encodedCount in 1uL..MAX_OBJECTS.toULong()) {
            "Automate flow declares an invalid top-level object count."
        }
        require(afterCount <= bytes.size) { "Truncated Automate .flo header." }

        return AutomateFloHeader(
            version = version,
            nextStatementId = nextId,
            topLevelObjectCount = encodedCount.toInt(),
            payloadOffset = afterCount
        )
    }

    private fun readUnsignedVarInt(bytes: ByteArray, start: Int): Pair<ULong, Int> {
        var result = 0uL
        var index = start

        for (byteIndex in 0 until 10) {
            require(index < bytes.size) { "Truncated Automate .flo variable-length integer." }
            val value = bytes[index++].toInt() and 0xFF

            if (byteIndex == 9) {
                require((value and 0xFE) == 0) {
                    "Overflowing Automate .flo 64-bit variable-length integer."
                }
            }

            result = result or ((value and 0x7F).toULong() shl (byteIndex * 7))
            if ((value and 0x80) == 0) return result to index
        }

        throw IllegalArgumentException("Malformed Automate .flo variable-length integer.")
    }

    private fun decodeZigZag(value: ULong): Long =
        (value shr 1).toLong() xor -((value and 1uL).toLong())
}
