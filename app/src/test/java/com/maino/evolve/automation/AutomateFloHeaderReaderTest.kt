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
                out.writeByte(0) // start of serialized block payload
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

    @Test fun rejectsHeaderWithoutSerializedPayload() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(0)
                out.writeByte(1)
            }
        }.toByteArray()
        assertNotNull(runCatching { AutomateFloHeaderReader.read(bytes) }.exceptionOrNull())
    }

    @Test fun rejectsVarintOverflowInTenthByte() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                repeat(9) { out.writeByte(0xFF) }
                out.writeByte(0x02)
            }
        }.toByteArray()
        assertNotNull(runCatching { AutomateFloHeaderReader.read(bytes) }.exceptionOrNull())
    }

    @Test fun rejectsUnreasonableObjectCount() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(2)
                repeat(9) { out.writeByte(0xFF) }
                out.writeByte(0x7F)
            }
        }.toByteArray()
        assertNotNull(runCatching { AutomateFloHeaderReader.read(bytes) }.exceptionOrNull())
    }
}
