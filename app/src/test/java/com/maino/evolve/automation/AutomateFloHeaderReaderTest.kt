package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloHeaderReaderTest {
    private fun writeUnsigned(out: ByteArrayOutputStream, value: Long) {
        var remaining = value
        while ((remaining and -128L) != 0L) {
            out.write(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        out.write((remaining and 0x7F).toInt())
    }

    private fun writeSigned(out: ByteArrayOutputStream, value: Long) {
        writeUnsigned(out, (value shl 1) xor (value shr 63))
    }

    private fun writeUtf(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeUnsigned(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun validDelayFlow(unknownChildType: Long? = null): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(114) }
        writeSigned(out, 2L)
        writeUnsigned(out, 1L)
        writeSigned(out, 1072L)
        writeSigned(out, 1L); writeSigned(out, 0L); writeSigned(out, 0L)
        if (unknownChildType != null) {
            writeSigned(out, unknownChildType)
            return out.toByteArray()
        }
        writeSigned(out, 1046L)
        writeSigned(out, 2L); writeSigned(out, 0L); writeSigned(out, 6L)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 104L)
        DataOutputStream(out).use { it.writeDouble(2.5) }
        writeUtf(out, "BingoNight fixture")
        out.write(0)
        out.write(0)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        return out.toByteArray()
    }

    @Test fun readsAutomateHeaderAndZigZagValues() {
        val header = AutomateFloHeaderReader.read(validDelayFlow())
        assertEquals(114, header.version)
        assertEquals(2L, header.nextStatementId)
        assertEquals(1, header.topLevelObjectCount)
    }

    @Test fun decodesKnownFlowBeginningAndDelayBlocks() {
        val parsed = AutomateFloBinaryReader.read(validDelayFlow())
        assertTrue(parsed.complete)
        assertEquals(2, parsed.blocks.size)
        assertEquals("Flow beginning", parsed.blocks[0].typeName)
        assertEquals("BingoNight fixture", parsed.blocks[0].fields["title"])
        assertEquals(2L, parsed.blocks[0].connections["onComplete"])
        assertEquals("Delay", parsed.blocks[1].typeName)
        assertEquals("2.5", parsed.blocks[1].fields["durationSeconds"])
    }

    @Test fun unknownBlockStopsDecodeButRetainsParsedPrefixAndOriginalFile() {
        val bytes = validDelayFlow(9999L)
        val result = AutomationImportService.import("fixture.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val decoded = result as AutomationImportResult.AutomateFloRecognized
        assertFalse(decoded.complete)
        assertEquals(9999L, decoded.unsupportedTypeId)
        assertEquals(1, decoded.parsedBlocks.size)
        assertEquals(bytes.toList(), java.util.Base64.getDecoder().decode(decoded.originalBase64).toList())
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
