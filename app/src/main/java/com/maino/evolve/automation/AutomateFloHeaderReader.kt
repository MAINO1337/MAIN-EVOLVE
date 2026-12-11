package com.maino.evolve.automation

import java.io.ByteArrayInputStream
import java.io.DataInputStream

data class AutomateFloHeader(val version: Int, val nextStatementId: Long, val topLevelObjectCount: Int)

object AutomateFloHeaderReader {
    private const val MAGIC = 0x4C41466C
    private const val MAX_OBJECTS = 10_000

    fun read(bytes: ByteArray): AutomateFloHeader {
        require(bytes.size >= 8) { "File is too short to be an Automate .flo file." }
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val magic = input.readInt()
        require(magic == MAGIC) { "Invalid Automate .flo signature." }
        val version = input.readUnsignedShort()
        val nextId = decodeZigZag(readUnsignedVarInt(input))
        val count = readUnsignedVarInt(input)
        require(count in 1L..MAX_OBJECTS.toLong()) { "Automate flow declares an invalid block count." }
        require(input.available() > 0) { "Automate .flo header has no serialized block payload." }
        return AutomateFloHeader(version, nextId, count.toInt())
    }

    private fun readUnsignedVarInt(input: DataInputStream): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val byte = input.readUnsignedByte()
            if (shift == 63 && byte != 0x01) {
                throw IllegalArgumentException("Automate .flo variable-length integer exceeds 64 bits.")
            }
            result = result or ((byte and 0x7F).toLong() shl shift)
            if ((byte and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("Malformed .flo variable-length integer.")
    }

    private fun decodeZigZag(value: Long): Long = (value ushr 1) xor -(value and 1L)
}
