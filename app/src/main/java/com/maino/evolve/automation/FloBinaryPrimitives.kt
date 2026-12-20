package com.maino.evolve.automation

/**
 * Bounded wire primitives for the LlamaLab Automate .flo binary format.
 *
 * Adapted from AutomateWebBuilder (MIT; Copyright (c) 2026 Automate Web Builder
 * contributors). Automate and its .flo format remain LlamaLab property.
 *
 * This is only the wire layer. It does not claim to decode object type IDs or
 * block payloads; those require versioned serialization metadata.
 */
internal class FloBinaryReader(
    private val data: ByteArray,
    private val maxFieldBytes: Int = DEFAULT_MAX_FIELD_BYTES
) {
    var position: Int = 0
        private set

    val remaining: Int get() = data.size - position

    private fun requireBytes(count: Int): Int {
        require(count >= 0 && count <= remaining) {
            "Unexpected end of .flo stream at byte $position (requested $count, remaining $remaining)."
        }
        val start = position
        position += count
        return start
    }

    fun readU8(): Int = data[requireBytes(1)].toInt() and 0xff

    fun readBytes(count: Int): ByteArray {
        require(count <= maxFieldBytes) { ".flo byte field exceeds the configured limit." }
        val start = requireBytes(count)
        return data.copyOfRange(start, start + count)
    }

    fun readI16(): Short {
        val p = requireBytes(2)
        return (((data[p].toInt() and 0xff) shl 8) or (data[p + 1].toInt() and 0xff)).toShort()
    }

    fun readU16(): Int {
        val p = requireBytes(2)
        return ((data[p].toInt() and 0xff) shl 8) or (data[p + 1].toInt() and 0xff)
    }

    fun readI32(): Int {
        val p = requireBytes(4)
        return ((data[p].toInt() and 0xff) shl 24) or
            ((data[p + 1].toInt() and 0xff) shl 16) or
            ((data[p + 2].toInt() and 0xff) shl 8) or
            (data[p + 3].toInt() and 0xff)
    }

    fun readI64(): Long {
        val high = readI32().toLong()
        val low = readI32().toLong() and 0xffff_ffffL
        return (high shl 32) or low
    }

    fun readF32(): Float = Float.fromBits(readI32())
    fun readF64(): Double = Double.fromBits(readI64())

    /** Unsigned LEB128 represented by the raw 64-bit bit pattern of a Long. */
    fun readUVarLong(): Long {
        var result = 0L
        for (index in 0 until 10) {
            val byte = readU8()
            if (index == 9 && (byte and 0xfe) != 0) {
                throw IllegalArgumentException(".flo variable-length integer exceeds 64 bits.")
            }
            result = result or ((byte and 0x7f).toLong() shl (index * 7))
            if ((byte and 0x80) == 0) return result
        }
        throw IllegalArgumentException("Malformed .flo variable-length integer.")
    }

    fun readUVarInt(maxValue: Int = Int.MAX_VALUE): Int {
        val raw = readUVarLong()
        require(raw >= 0L && raw <= maxValue.toLong()) {
            ".flo unsigned integer is outside the supported range."
        }
        return raw.toInt()
    }

    fun readSVar32(): Int {
        val raw = readUVarLong()
        require(raw ushr 32 == 0L) { ".flo signed 32-bit integer exceeds its wire range." }
        val value = raw.toInt()
        return (value ushr 1) xor -(value and 1)
    }

    fun readSVar64(): Long {
        val raw = readUVarLong()
        return (raw ushr 1) xor -(raw and 1L)
    }

    /** Java modified UTF-8; v35+ uses a varint byte-length, older files use u16. */
    fun readModifiedUtf8(variableLengthPrefix: Boolean): String {
        val byteLength = if (variableLengthPrefix) readUVarInt(maxFieldBytes) else readU16()
        require(byteLength <= maxFieldBytes) { ".flo string exceeds the configured limit." }
        return decodeModifiedUtf8(readBytes(byteLength))
    }

    companion object {
        const val DEFAULT_MAX_FIELD_BYTES = 5 * 1024 * 1024

        fun decodeModifiedUtf8(bytes: ByteArray): String {
            val out = StringBuilder(bytes.size)
            var i = 0
            while (i < bytes.size) {
                val first = bytes[i].toInt() and 0xff
                when {
                    first in 0x01..0x7f -> {
                        out.append(first.toChar())
                        i++
                    }
                    (first and 0xe0) == 0xc0 -> {
                        require(i + 1 < bytes.size) { "Truncated .flo modified UTF-8 sequence." }
                        val second = bytes[i + 1].toInt() and 0xff
                        require((second and 0xc0) == 0x80) { "Invalid .flo modified UTF-8 continuation byte." }
                        val value = ((first and 0x1f) shl 6) or (second and 0x3f)
                        require(value == 0 || value >= 0x80) { "Overlong .flo modified UTF-8 sequence." }
                        out.append(value.toChar())
                        i += 2
                    }
                    (first and 0xf0) == 0xe0 -> {
                        require(i + 2 < bytes.size) { "Truncated .flo modified UTF-8 sequence." }
                        val second = bytes[i + 1].toInt() and 0xff
                        val third = bytes[i + 2].toInt() and 0xff
                        require((second and 0xc0) == 0x80 && (third and 0xc0) == 0x80) {
                            "Invalid .flo modified UTF-8 continuation byte."
                        }
                        val value = ((first and 0x0f) shl 12) or
                            ((second and 0x3f) shl 6) or (third and 0x3f)
                        require(value >= 0x800) { "Overlong .flo modified UTF-8 sequence." }
                        out.append(value.toChar())
                        i += 3
                    }
                    else -> throw IllegalArgumentException("Invalid .flo modified UTF-8 leading byte.")
                }
            }
            return out.toString()
        }
    }
}

/** Big-endian writer paired with [FloBinaryReader]. */
internal class FloBinaryWriter(initialCapacity: Int = 1024) {
    private var buffer = ByteArray(initialCapacity.coerceAtLeast(16))
    var size: Int = 0
        private set

    private fun reserve(count: Int): Int {
        require(count >= 0 && size <= Int.MAX_VALUE - count) { ".flo output size overflow." }
        val start = size
        val required = size + count
        if (required > buffer.size) {
            var capacity = buffer.size
            while (capacity < required) {
                capacity = if (capacity > Int.MAX_VALUE / 2) required else capacity * 2
            }
            buffer = buffer.copyOf(capacity)
        }
        size = required
        return start
    }

    fun writeU8(value: Int) {
        buffer[reserve(1)] = value.toByte()
    }

    fun writeBytes(value: ByteArray) {
        value.copyInto(buffer, reserve(value.size))
    }

    fun writeI16(value: Short) {
        val p = reserve(2)
        buffer[p] = (value.toInt() ushr 8).toByte()
        buffer[p + 1] = value.toByte()
    }

    fun writeU16(value: Int) {
        require(value in 0..0xffff) { "Unsigned 16-bit value out of range." }
        val p = reserve(2)
        buffer[p] = (value ushr 8).toByte()
        buffer[p + 1] = value.toByte()
    }

    fun writeI32(value: Int) {
        val p = reserve(4)
        for (i in 0..3) buffer[p + i] = (value ushr (24 - i * 8)).toByte()
    }

    fun writeI64(value: Long) {
        writeI32((value ushr 32).toInt())
        writeI32(value.toInt())
    }

    fun writeF32(value: Float) = writeI32(value.toBits())
    fun writeF64(value: Double) = writeI64(value.toBits())

    /** Writes an unsigned 64-bit LEB128 value supplied as a raw Long bit pattern. */
    fun writeUVarLong(value: Long) {
        var remaining = value
        do {
            var byte = (remaining and 0x7fL).toInt()
            remaining = remaining ushr 7
            if (remaining != 0L) byte = byte or 0x80
            writeU8(byte)
        } while (remaining != 0L)
    }

    fun writeUVarInt(value: Int) {
        require(value >= 0) { "Unsigned .flo integer cannot be negative." }
        writeUVarLong(value.toLong())
    }

    fun writeSVar32(value: Int) {
        val encoded = ((value shl 1) xor (value shr 31)).toLong() and 0xffff_ffffL
        writeUVarLong(encoded)
    }

    fun writeSVar64(value: Long) {
        writeUVarLong((value shl 1) xor (value shr 63))
    }

    fun writeModifiedUtf8(value: String?, variableLengthPrefix: Boolean) {
        val encoded = encodeModifiedUtf8(value.orEmpty())
        if (variableLengthPrefix) writeUVarInt(encoded.size) else writeU16(encoded.size)
        writeBytes(encoded)
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    companion object {
        fun encodeModifiedUtf8(value: String): ByteArray {
            val out = ByteArrayOutputStreamBuilder(value.length)
            for (char in value) {
                val c = char.code
                when {
                    c == 0 -> { out.write(0xc0); out.write(0x80) }
                    c <= 0x7f -> out.write(c)
                    c <= 0x7ff -> {
                        out.write(0xc0 or (c shr 6))
                        out.write(0x80 or (c and 0x3f))
                    }
                    else -> {
                        out.write(0xe0 or (c shr 12))
                        out.write(0x80 or ((c shr 6) and 0x3f))
                        out.write(0x80 or (c and 0x3f))
                    }
                }
            }
            return out.toByteArray()
        }
    }
}

/** Small allocation helper to avoid exposing a mutable stream implementation. */
private class ByteArrayOutputStreamBuilder(initialCapacity: Int) {
    private var data = ByteArray(initialCapacity.coerceAtLeast(16))
    private var length = 0
    fun write(value: Int) {
        if (length == data.size) data = data.copyOf(data.size * 2)
        data[length++] = value.toByte()
    }
    fun toByteArray(): ByteArray = data.copyOf(length)
}
