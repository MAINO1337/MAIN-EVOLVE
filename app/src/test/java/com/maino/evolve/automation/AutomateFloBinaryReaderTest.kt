package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateFloBinaryReaderTest {
    @Test fun readsUnsignedAndSignedLeb128() {
        val reader = AutomateFloBinaryReader(byteArrayOf(0xAC.toByte(), 0x02, 0x09))
        assertEquals(300uL, reader.readUnsignedVarInt())
        assertEquals(-5L, reader.readSignedVarInt())
        assertEquals(0, reader.remaining)
    }

    @Test fun readsModifiedUtf8IncludingNullAndSurrogateCodeUnits() {
        val bytes = byteArrayOf(
            0x07, // seven encoded bytes
            0x41, // A
            0xC0.toByte(), 0x80.toByte(), // modified UTF-8 NUL
            0xE2.toByte(), 0x82.toByte(), 0xAC.toByte(), // Euro
            0x42 // B
        )
        // Length is actually seven bytes: A + NUL(2) + Euro(3) + B = 7.
        val reader = AutomateFloBinaryReader(bytes)
        assertEquals("A\u0000€B", reader.readModifiedUtf8())
        assertEquals(0, reader.remaining)
    }

    @Test fun rejectsTruncatedAndOverflowingVarints() {
        val truncated = runCatching {
            AutomateFloBinaryReader(byteArrayOf(0x80.toByte())).readUnsignedVarInt()
        }.exceptionOrNull()
        assertTrue(truncated is IllegalArgumentException)

        val overflow = runCatching {
            AutomateFloBinaryReader(ByteArray(10) { if (it == 9) 0x02 else 0x80.toByte() })
                .readUnsignedVarInt()
        }.exceptionOrNull()
        assertTrue(overflow is IllegalArgumentException)
    }

    @Test fun rejectsStringLengthBeyondConfiguredLimit() {
        val error = runCatching {
            AutomateFloBinaryReader(byteArrayOf(0x05), maxStringBytes = 4).readModifiedUtf8()
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun parsesNullNewObjectAndBackReferenceTokens() {
        val reader = AutomateFloBinaryReader(byteArrayOf(0, 0xE0.toByte(), 0x10, 0x01))
        val table = AutomateFloObjectTable<String>()
        assertTrue(table.readToken(reader) is AutomateFloObjectToken.NullObject)
        assertEquals(AutomateFloObjectToken.NewObject(1072), table.readToken(reader))
        table.register("beginning")
        assertEquals(AutomateFloObjectToken.BackReference(0), table.readToken(reader))
        assertEquals("beginning", table.resolve(0))
    }

    @Test fun rejectsInvalidObjectBackReferences() {
        val table = AutomateFloObjectTable<String>()
        val error = runCatching {
            table.readToken(AutomateFloBinaryReader(byteArrayOf(0x01))) // signed -1 => index 0
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
