package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloHeaderReaderTest {
    @Test fun readsAutomateHeaderAndZigZagValues() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(10) // zigzag(5)
                out.writeByte(3) // three top-level objects
            }
        }.toByteArray()
        val header = AutomateFloHeaderReader.read(bytes)
        assertEquals(114, header.version)
        assertEquals(5L, header.nextStatementId)
        assertEquals(3, header.topLevelObjectCount)
    }

    @Test fun rejectsWrongMagic() {
        val bytes = byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0)
        assertNotNull(runCatching { AutomateFloHeaderReader.read(bytes) }.exceptionOrNull())
    }

    @Test fun rejectsUnreasonableObjectCount() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(2)
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0xFF.toByte())
                out.writeByte(0x7F)
            }
        }.toByteArray()
        assertNotNull(runCatching { AutomateFloHeaderReader.read(bytes) }.exceptionOrNull())
    }
}
