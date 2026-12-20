package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class FloBinaryPrimitivesTest {
    @Test fun readsAndWritesBigEndianScalars() {
        val writer = FloBinaryWriter()
        writer.writeI16(0x1234.toShort())
        writer.writeU16(0xabcd)
        writer.writeI32(0x12345678)
        writer.writeI64(0x0123456789abcdefL)
        writer.writeF32(1.5f)
        writer.writeF64(-123.25)

        val reader = FloBinaryReader(writer.toByteArray())
        assertEquals(0x1234.toShort(), reader.readI16())
        assertEquals(0xabcd, reader.readU16())
        assertEquals(0x12345678, reader.readI32())
        assertEquals(0x0123456789abcdefL, reader.readI64())
        assertEquals(1.5f, reader.readF32())
        assertEquals(-123.25, reader.readF64(), 0.0)
        assertEquals(0, reader.remaining)
    }

    @Test fun zigZag32RoundTripsBoundaries() {
        val values = listOf(Int.MIN_VALUE, -1000, -1, 0, 1, 1000, Int.MAX_VALUE)
        val writer = FloBinaryWriter()
        values.forEach(writer::writeSVar32)
        val reader = FloBinaryReader(writer.toByteArray())
        values.forEach { assertEquals(it, reader.readSVar32()) }
    }

    @Test fun zigZag64RoundTripsBoundaries() {
        val values = listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE)
        val writer = FloBinaryWriter()
        values.forEach(writer::writeSVar64)
        val reader = FloBinaryReader(writer.toByteArray())
        values.forEach { assertEquals(it, reader.readSVar64()) }
    }

    @Test fun unsignedVarintSupportsFull64BitDomain() {
        val values = listOf(0L, 1L, 127L, 128L, Long.MAX_VALUE, Long.MIN_VALUE, -1L)
        val writer = FloBinaryWriter()
        values.forEach(writer::writeUVarLong)
        val reader = FloBinaryReader(writer.toByteArray())
        values.forEach { assertEquals(it, reader.readUVarLong()) }
    }

    @Test fun modifiedUtf8RoundTripsNullBmpAndSupplementaryCharacters() {
        val value = "A\u0000é漢🙂"
        val writer = FloBinaryWriter()
        writer.writeModifiedUtf8(value, variableLengthPrefix = true)
        val reader = FloBinaryReader(writer.toByteArray())
        assertEquals(value, reader.readModifiedUtf8(variableLengthPrefix = true))
        assertEquals(0, reader.remaining)
    }

    @Test fun legacyModifiedUtf8UsesUnsignedShortLength() {
        val writer = FloBinaryWriter()
        writer.writeModifiedUtf8("legacy", variableLengthPrefix = false)
        assertEquals("legacy", FloBinaryReader(writer.toByteArray()).readModifiedUtf8(false))
    }

    @Test fun rejectsTruncatedAndOverlongVarints() {
        assertThrows(IllegalArgumentException::class.java) {
            FloBinaryReader(byteArrayOf(0x80.toByte())).readUVarLong()
        }
        assertThrows(IllegalArgumentException::class.java) {
            FloBinaryReader(ByteArray(10) { 0xff.toByte() }).readUVarLong()
        }
    }

    @Test fun rejectsMalformedModifiedUtf8() {
        assertThrows(IllegalArgumentException::class.java) {
            FloBinaryReader.decodeModifiedUtf8(byteArrayOf(0xc2.toByte()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FloBinaryReader.decodeModifiedUtf8(byteArrayOf(0xf0.toByte(), 0x9f.toByte(), 0x99.toByte(), 0x82.toByte()))
        }
    }

    @Test fun readerHonoursArrayOffsetAndBounds() {
        val backing = byteArrayOf(99, 0x12, 0x34, 88)
        val slice = backing.copyOfRange(1, 3)
        val reader = FloBinaryReader(slice)
        assertEquals(0x1234, reader.readU16())
        assertThrows(IllegalArgumentException::class.java) { reader.readU8() }
    }
}
