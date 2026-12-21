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

    private fun validDelayFlow(unknownChildType: Long? = null, version: Int = 114): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(version) }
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

    @Test fun preservesUnknownFormatVersionsWithoutAttemptingBlockDecoding() {
        val bytes = validDelayFlow(version = 115)
        val result = AutomationImportService.import("future-version.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals(115, imported.unsupportedVersion)
        assertTrue(imported.parsedBlocks.isEmpty())
        assertEquals(bytes.toList(), java.util.Base64.getDecoder().decode(imported.originalBase64).toList())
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

    @Test fun decodesAdditionalDecisionAndActionSerializers() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(114) }
        writeSigned(out, 15L)
        writeUnsigned(out, 6L)

        // WifiEnabled: statement base, positive, negative, continuity.
        writeSigned(out, 1147L)
        writeSigned(out, 10L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L); writeSigned(out, 0L); writeSigned(out, 0L)

        // WifiSetState: statement base, onComplete, state expression.
        writeSigned(out, 1149L)
        writeSigned(out, 11L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 104L); DataOutputStream(out).use { it.writeDouble(1.0) }

        // BatteryLevel: decision base, continuity, min, max, variable.
        writeSigned(out, 1021L)
        writeSigned(out, 12L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 104L); DataOutputStream(out).use { it.writeDouble(0.2) }
        writeSigned(out, 104L); DataOutputStream(out).use { it.writeDouble(0.8) }
        writeSigned(out, 0L)

        // BluetoothEnabled: same verified intermittent-decision base.
        writeSigned(out, 1155L)
        writeSigned(out, 13L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L); writeSigned(out, 0L); writeSigned(out, 0L)

        // ScreenBrightnessSet: action base plus four expression fields.
        writeSigned(out, 1114L)
        writeSigned(out, 14L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 104L); DataOutputStream(out).use { it.writeDouble(0.5) }
        writeSigned(out, 0L); writeSigned(out, 0L); writeSigned(out, 0L)

        // LogAppend: action base, message expression, logging option.
        writeSigned(out, 1093L)
        writeSigned(out, 15L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 106L); writeUtf(out, "diagnostic")
        writeSigned(out, 0L)

        val parsed = AutomateFloBinaryReader.read(out.toByteArray())
        assertTrue(parsed.complete)
        assertEquals(6, parsed.blocks.size)
        assertEquals("Wi-Fi enabled?", parsed.blocks[0].typeName)
        assertEquals("1.0", parsed.blocks[1].fields["state"])
        assertEquals("0.2", parsed.blocks[2].fields["minLevel"])
        assertEquals("0.8", parsed.blocks[2].fields["maxLevel"])
        assertEquals("Bluetooth enabled?", parsed.blocks[3].typeName)
        assertEquals("0.5", parsed.blocks[4].fields["level"])
        assertEquals("diagnostic", parsed.blocks[5].fields["message"])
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

    @Test fun resolvesBackReferencesToPreviouslyCompletedObjects() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(114) }
        writeSigned(out, 11L)
        writeUnsigned(out, 2L)

        // First LogAppend stores a StringExpr in seen index 1.
        writeSigned(out, 1093L)
        writeSigned(out, 10L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 106L); writeUtf(out, "shared message")
        writeSigned(out, 0L)

        // Second LogAppend refers back to the fully parsed StringExpr at index 1.
        writeSigned(out, 1093L)
        writeSigned(out, 11L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, -2L)
        writeSigned(out, 0L)

        val parsed = AutomateFloBinaryReader.read(out.toByteArray())
        assertTrue(parsed.complete)
        assertEquals(2, parsed.blocks.size)
        assertEquals("shared message", parsed.blocks[0].fields["message"])
        assertEquals("shared message", parsed.blocks[1].fields["message"])
    }

    @Test fun resolvesSelfReferencesWithinTheObjectGraph() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(114) }
        writeSigned(out, 1L)
        writeUnsigned(out, 1L)
        writeSigned(out, 1072L)
        writeSigned(out, 1L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, -1L) // FlowBeginning points to itself through the registered object table.
        writeUtf(out, "cyclic reference")
        out.write(0); out.write(0)
        writeSigned(out, 0L); writeSigned(out, 0L)

        val parsed = AutomateFloBinaryReader.read(out.toByteArray())
        assertTrue(parsed.complete)
        assertEquals(1, parsed.blocks.size)
        assertEquals(1L, parsed.blocks.single().connections["onComplete"])
    }

    @Test fun reportsTrailingBytesWithoutDiscardingDecodedGraph() {
        val bytes = validDelayFlow() + byteArrayOf(0x55)
        val parsed = AutomateFloBinaryReader.read(bytes)
        assertFalse(parsed.complete)
        assertEquals(1, parsed.trailingBytes)
        assertEquals(2, parsed.blocks.size)
    }

    @Test fun rejectsInvalidObjectBackReferences() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { it.writeInt(0x4C41466C); it.writeShort(114) }
        writeSigned(out, 1L)
        writeUnsigned(out, 1L)
        writeSigned(out, 1072L)
        writeSigned(out, 1L); writeSigned(out, 0L); writeSigned(out, 0L)
        writeSigned(out, -2L) // index 1 does not exist yet

        val error = runCatching { AutomateFloBinaryReader.read(out.toByteArray()) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error?.message.orEmpty().contains("back-reference"))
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
