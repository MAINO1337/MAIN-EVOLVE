package com.maino.evolve.automation

/**
 * Bounds-checked primitives for the LlamaLab Automate .flo wire format.
 *
 * This is a low-level reader only. It does not infer block field layouts and
 * must not be treated as a complete .flo graph decoder.
 */
class AutomateFloBinaryReader(
    private val data: ByteArray,
    private val maxStringBytes: Int = DEFAULT_MAX_STRING_BYTES
) {
    companion object {
        const val DEFAULT_MAX_STRING_BYTES = 1024 * 1024
    }

    var position: Int = 0
        private set

    val remaining: Int get() = data.size - position

    fun readUnsignedByte(): Int {
        requireAvailable(1)
        return data[position++].toInt() and 0xFF
    }

    fun readBytes(length: Int): ByteArray {
        require(length >= 0) { "Negative .flo byte count." }
        requireAvailable(length)
        val result = data.copyOfRange(position, position + length)
        position += length
        return result
    }

    /** Reads an unsigned LEB128 value, preserving the full 64-bit bit pattern. */
    fun readUnsignedVarInt(): ULong {
        var result = 0uL
        for (index in 0 until 10) {
            val next = readUnsignedByte()
            if (index == 9) {
                require((next and 0xFE) == 0) { "Overflowing .flo 64-bit variable-length integer." }
            }
            result = result or ((next and 0x7F).toULong() shl (index * 7))
            if ((next and 0x80) == 0) return result
        }
        throw IllegalArgumentException("Malformed .flo variable-length integer.")
    }

    /** Reads a signed zig-zag LEB128 value. */
    fun readSignedVarInt(): Long {
        val value = readUnsignedVarInt()
        return (value shr 1).toLong() xor -((value and 1uL).toLong())
    }

    /**
     * Reads Automate's length-prefixed modified UTF-8 string representation.
     * Length is an unsigned LEB128 byte count, not Java DataInput's u16 prefix.
     */
    fun readModifiedUtf8(): String {
        val length = readUnsignedVarInt()
        require(length <= maxStringBytes.toULong()) { ".flo string exceeds the configured size limit." }
        val bytes = readBytes(length.toInt())
        return decodeModifiedUtf8(bytes)
    }

    fun requireFullyConsumed() {
        require(remaining == 0) { "Unexpected trailing .flo data ($remaining bytes)." }
    }

    private fun requireAvailable(length: Int) {
        require(length <= remaining) { "Truncated .flo data at byte $position (need $length, have $remaining)." }
    }

    private fun decodeModifiedUtf8(bytes: ByteArray): String {
        val output = StringBuilder(bytes.size)
        var index = 0
        while (index < bytes.size) {
            val first = bytes[index].toInt() and 0xFF
            when {
                first in 0x01..0x7F -> {
                    output.append(first.toChar())
                    index++
                }
                first == 0x00 -> {
                    throw IllegalArgumentException("Raw NUL byte is invalid in modified UTF-8.")
                }
                first in 0xC0..0xDF -> {
                    require(index + 1 < bytes.size) { "Truncated modified UTF-8 two-byte sequence." }
                    val second = bytes[index + 1].toInt() and 0xFF
                    require((second and 0xC0) == 0x80) { "Invalid modified UTF-8 continuation byte." }
                    val value = ((first and 0x1F) shl 6) or (second and 0x3F)
                    require(value != 0 || (first == 0xC0 && second == 0x80)) { "Invalid modified UTF-8 NUL encoding." }
                    require(value >= 0x80 || value == 0) { "Overlong modified UTF-8 sequence." }
                    output.append(value.toChar())
                    index += 2
                }
                first in 0xE0..0xEF -> {
                    require(index + 2 < bytes.size) { "Truncated modified UTF-8 three-byte sequence." }
                    val second = bytes[index + 1].toInt() and 0xFF
                    val third = bytes[index + 2].toInt() and 0xFF
                    require((second and 0xC0) == 0x80 && (third and 0xC0) == 0x80) {
                        "Invalid modified UTF-8 continuation byte."
                    }
                    val value = ((first and 0x0F) shl 12) or ((second and 0x3F) shl 6) or (third and 0x3F)
                    require(value >= 0x800) { "Overlong modified UTF-8 sequence." }
                    output.append(value.toChar())
                    index += 3
                }
                else -> throw IllegalArgumentException("Unsupported modified UTF-8 lead byte 0x${first.toString(16)}.")
            }
        }
        return output.toString()
    }
}

sealed class AutomateFloObjectToken {
    data object NullObject : AutomateFloObjectToken()
    data class BackReference(val index: Int) : AutomateFloObjectToken()
    data class NewObject(val typeId: Int) : AutomateFloObjectToken()
}

/** Reads object tags and validates back-reference indices without guessing object layouts. */
class AutomateFloObjectTable<T> {
    private val objects = mutableListOf<T>()

    val size: Int get() = objects.size

    fun readToken(reader: AutomateFloBinaryReader): AutomateFloObjectToken {
        val typeId = reader.readSignedVarInt()
        return when {
            typeId == 0L -> AutomateFloObjectToken.NullObject
            typeId < 0L -> {
                val index = -typeId - 1L
                require(index <= Int.MAX_VALUE.toLong() && index < objects.size) {
                    "Invalid .flo object back-reference: $index."
                }
                AutomateFloObjectToken.BackReference(index.toInt())
            }
            else -> {
                require(typeId <= Int.MAX_VALUE.toLong()) { "Unsupported .flo object type identifier." }
                AutomateFloObjectToken.NewObject(typeId.toInt())
            }
        }
    }

    fun register(value: T): Int {
        objects += value
        return objects.lastIndex
    }

    fun resolve(index: Int): T {
        require(index in objects.indices) { "Invalid .flo object back-reference: $index." }
        return objects[index]
    }
}
