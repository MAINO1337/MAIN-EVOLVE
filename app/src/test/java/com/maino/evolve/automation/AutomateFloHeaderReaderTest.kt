package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloHeaderReaderTest {
    private fun header(nextIdEncoded: ByteArray = byteArrayOf(10), countEncoded: ByteArray = byteArrayOf(1)): ByteArray =
        ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(115)
                out.write(nextIdEncoded)
                out.write(countEncoded)
            }
        }.toByteArray()

    @Test fun readsVersionNextStatementIdAndObjectCount() {
        val result = AutomateFloHeaderReader.read(header())
        assertEquals(115, result.version)
        assertEquals(5L, result.nextStatementId)
        assertEquals(1, result.topLevelObjectCount)
        assertEquals(8, result.payloadOffset)
    }

    @Test fun reportsVariableLengthHeaderOffset() {
        val result = AutomateFloHeaderReader.read(header(nextIdEncoded = byteArrayOf(0xAC.toByte(), 0x01)))
        assertEquals(9, result.payloadOffset)
    }

    @Test fun decodesNegativeStatementId() {
        val result = AutomateFloHeaderReader.read(header(nextIdEncoded = byteArrayOf(9)))
        assertEquals(-5L, result.nextStatementId)
    }

    @Test fun rejectsInvalidMagic() {
        val bytes = header().also { it[0] = 0 }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloHeaderReader.read(bytes)
        }
    }

    @Test fun rejectsTruncatedVariableLengthIntegers() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloHeaderReader.read(header(nextIdEncoded = byteArrayOf(0x80.toByte())))
        }
    }

    @Test fun rejectsOverflowingTenByteVariableLengthIntegers() {
        val overflow = ByteArray(10) { if (it == 9) 0x02 else 0x80.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloHeaderReader.read(header(nextIdEncoded = overflow))
        }
    }

    @Test fun rejectsZeroAndExcessiveObjectCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloHeaderReader.read(header(countEncoded = byteArrayOf(0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloHeaderReader.read(header(countEncoded = byteArrayOf(0x91.toByte(), 0x4E)))
        }
    }
}
