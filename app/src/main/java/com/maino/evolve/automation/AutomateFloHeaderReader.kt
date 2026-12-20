package com.maino.evolve.automation

data class AutomateFloHeader(val version: Int, val nextStatementId: Long, val topLevelObjectCount: Int)

/**
 * Reads only the fixed .flo header. The object graph remains undecoded until a
 * verified, versioned serialization schema is integrated.
 */
object AutomateFloHeaderReader {
    private const val MAGIC = 0x4C41466C
    private const val MAX_OBJECTS = 10_000

    fun read(bytes: ByteArray): AutomateFloHeader {
        require(bytes.size >= 8) { "File is too short to be an Automate .flo file." }
        val input = FloBinaryReader(bytes)
        require(input.readI32() == MAGIC) { "Invalid Automate .flo signature." }
        val version = input.readU16()
        val nextId = input.readSVar64()
        val count = input.readUVarInt(MAX_OBJECTS)
        require(count in 1..MAX_OBJECTS) { "Automate flow declares an invalid block count." }
        require(input.remaining > 0) { "Automate .flo header has no serialized block payload." }
        return AutomateFloHeader(version, nextId, count)
    }
}
