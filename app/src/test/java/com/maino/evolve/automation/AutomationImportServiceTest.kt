package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomationImportServiceTest {
    @Test fun preservesRecognizedFloBytesAndMetadata() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(10)
                out.writeByte(1)
            }
        }.toByteArray()
        val result = AutomationImportService.import("my-flow.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals(1, imported.header.topLevelObjectCount)
        assertEquals(bytes.size, imported.inspection.byteSize)
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), imported.originalBase64)
    }

    @Test fun rejectsInvalidFloFile() {
        val result = AutomationImportService.import("broken.flo", byteArrayOf(1, 2, 3, 4))
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun recognizesFloByMagicEvenWhenExtensionIsMissing() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 114, 10, 1)
        val result = AutomationImportService.import("download", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals("BINARY_SIGNATURE", imported.detectionMethod)
        assertFalse(imported.filenameExtensionMismatch)
    }

    @Test fun recognizesFloByMagicEvenWhenExtensionIsMisleading() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 114, 10, 1)
        val result = AutomationImportService.import("download.bin", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals("BINARY_SIGNATURE", imported.detectionMethod)
        assertTrue(imported.filenameExtensionMismatch)
        assertEquals("download.bin", imported.sourceFilename)
    }

    @Test fun recognizesFloExtensionCaseInsensitively() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 114, 10, 1)
        val imported = AutomationImportService.import("CAPTIVE-PORTAL.FLO", bytes)
            as AutomationImportResult.AutomateFloRecognized
        assertEquals("EXTENSION_AND_SIGNATURE", imported.detectionMethod)
        assertFalse(imported.filenameExtensionMismatch)
    }

    @Test fun rejectsFilesOverFiveMegabytesBeforeParsing() {
        val bytes = ByteArray(5 * 1024 * 1024 + 1)
        val result = AutomationImportService.import("oversized.flo", bytes)
        assertTrue(result is AutomationImportResult.Unsupported)
        assertEquals("Import is limited to 5 MB per file.", (result as AutomationImportResult.Unsupported).message)
    }

    @Test fun extensionOnlyClaimWithInvalidSignatureIsRejected() {
        val result = AutomationImportService.import("not-really-a-flow.flo", byteArrayOf(1, 2, 3, 4))
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun v114EnvelopeWithUnvalidatedPayloadRemainsRecognizedAndBytePreserved() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 114, 10, 1)
        val result = AutomationImportService.import("unverified-v114.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertNull(imported.decodedFlow)
        assertFalse(imported.inspection.graphDecoded)
        assertEquals(AutomateFloCompatibilityLevel.VERIFIED_ENVELOPE_ONLY, imported.inspection.versionProfile.compatibilityLevel)
        assertTrue(imported.message.contains("graph was not decoded"))
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), imported.originalBase64)
    }

    @Test fun version115IsPreservedWithoutAttemptingGraphDecode() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 115, 10, 1)
        val result = AutomationImportService.import("sample-v115.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertNull(imported.decodedFlow)
        assertFalse(imported.inspection.graphDecoded)
        assertEquals(AutomateFloCompatibilityLevel.SAMPLE_CONFIRMED_ENVELOPE_ONLY,
            imported.inspection.versionProfile.compatibilityLevel)
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), imported.originalBase64)
    }

    @Test fun unknownVersionIsPreservedButNeverDecoded() {
        val bytes = byteArrayOf(0x4C, 0x41, 0x46, 0x6C, 0, 116, 10, 1)
        val result = AutomationImportService.import("future.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertNull(imported.decodedFlow)
        assertFalse(imported.inspection.graphDecoded)
        assertEquals(AutomateFloCompatibilityLevel.UNKNOWN_VERSION,
            imported.inspection.versionProfile.compatibilityLevel)
    }

    @Test fun preservesUnknownNativeBlockTypeAsOpaque() {
        val json = """{"format":"MAINO_FLOW","version":1,"id":"f","name":"unknown","nodes":[{"id":"n","type":"FUTURE_BLOCK_999","title":"Future","config":{"x":"1"}}],"connections":[]}"""
        val flow = AutomationFlowCodec.decode(json)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, flow.nodes.single().type)
        assertEquals("FUTURE_BLOCK_999", flow.nodes.single().config["unmappedType"])
        assertEquals("1", flow.nodes.single().config["x"])
    }
}
