package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64

class AutomateFloArchiveTest {
    private fun importedFlow(bytes: ByteArray = sampleFlo()): AutomationFlow {
        val inspection = AutomateFloInspector.inspect(bytes)
        val node = AutomationNode(
            type = AutomationBlockType.OPAQUE_IMPORTED,
            title = "Automate import",
            config = mapOf(
                "rawBase64" to Base64.getEncoder().encodeToString(bytes),
                "sha256" to inspection.sha256,
                "byteSize" to inspection.byteSize.toString(),
                "automateVersion" to inspection.header.version.toString(),
                "blockCount" to inspection.header.topLevelObjectCount.toString(),
                "nextStatementId" to inspection.header.nextStatementId.toString()
            )
        )
        return AutomationFlow(
            name = "Portal / test",
            nodes = listOf(node),
            sourceFormat = "LLAMALAB_FLO_OPAQUE",
            sourceVersion = inspection.header.version.toString()
        )
    }

    private fun sampleFlo(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            out.writeByte(10) // zig-zag encoded next statement ID = 5
            out.writeByte(1) // one top-level object
        }
    }.toByteArray()

    @Test fun restoresOriginalFloBytesExactly() {
        val original = sampleFlo()
        assertArrayEquals(original, AutomateFloArchive.restoreOriginalBytes(importedFlow(original)))
    }

    @Test fun rejectsChangedPreservedBytesWhenFingerprintNoLongerMatches() {
        val flow = importedFlow()
        val changedNode = flow.nodes.single().copy(
            config = flow.nodes.single().config + ("rawBase64" to Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        )
        val changed = flow.copy(nodes = listOf(changedNode))
        val error = runCatching { AutomateFloArchive.restoreOriginalBytes(changed) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun rejectsFlowAfterOpaqueImportRecordIsMixedWithOtherBlocks() {
        val flow = importedFlow()
        val changed = flow.copy(nodes = flow.nodes + AutomationNode(type = AutomationBlockType.LOG_EVENT))
        val error = runCatching { AutomateFloArchive.restoreOriginalBytes(changed) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun rejectsNonAutomateFlow() {
        val error = runCatching {
            AutomateFloArchive.restoreOriginalBytes(AutomationFlow(
                name = "native",
                nodes = listOf(AutomationNode(type = AutomationBlockType.OPAQUE_IMPORTED))
            ))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun filenameSanitizationCollapsesRepeatedUnsafeCharacters() {
        val flow = importedFlow().copy(name = "  Portal /   Wi-Fi: Recovery!!!  ")
        assertEquals("Portal_Wi-Fi_Recovery_v114.flo", AutomateFloArchive.suggestedFilename(flow))
    }

    @Test fun filenameSanitizationLimitsLengthAndProvidesFallback() {
        val longName = importedFlow().copy(name = "A".repeat(100))
        assertEquals("${"A".repeat(60)}_v114.flo", AutomateFloArchive.suggestedFilename(longName))
        val blankName = importedFlow().copy(name = " !!! ")
        assertEquals("automate_flow_v114.flo", AutomateFloArchive.suggestedFilename(blankName))
    }

    @Test fun importedFloSurvivesNativeSaveAndReloadBeforeOriginalExport() {
        val original = sampleFlo()
        val imported = importedFlow(original)
        val persisted = AutomationFlowCodec.encode(imported)
        val reloaded = AutomationFlowCodec.decode(persisted)
        assertEquals(imported, reloaded)
        assertArrayEquals(original, AutomateFloArchive.restoreOriginalBytes(reloaded))
    }

    @Test fun compatibilityDiagnosticsDoNotBreakOriginalArchiveRoundTrip() {
        val original = sampleFlo()
        val imported = importedFlow(original)
        val node = imported.nodes.single()
        val diagnosed = imported.copy(nodes = listOf(node.copy(config = node.config + mapOf(
            "compatibilityLevel" to "SAMPLE_CONFIRMED_ENVELOPE_ONLY",
            "graphDecodeStatus" to "NOT DECODED — ORIGINAL BYTES PRESERVED",
            "graphCompatibilitySummary" to "Envelope confirmed; graph not decoded."
        ))))
        val reloaded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(diagnosed))
        assertEquals(diagnosed, reloaded)
        assertArrayEquals(original, AutomateFloArchive.restoreOriginalBytes(reloaded))
    }

    @Test fun decodedGraphCanRetainAndExportItsOriginalArchive() {
        val original = sampleFlo()
        val imported = importedFlow(original)
        val root = AutomationNode(
            id = "automate-5",
            type = AutomationBlockType.TRIGGER,
            config = imported.nodes.single().config
        )
        val decoded = AutomationFlow(
            name = "Decoded flow",
            nodes = listOf(root, AutomationNode(type = AutomationBlockType.WAIT)),
            connections = listOf(AutomationConnection(root.id, "NEXT", "unused")),
            sourceFormat = "LLAMALAB_FLO_DECODED_V114",
            sourceVersion = "114"
        )
        val restored = AutomateFloArchive.restoreOriginalBytes(decoded)
        assertArrayEquals(original, restored)
    }


    private fun withArchiveConfig(flow: AutomationFlow, key: String, value: String): AutomationFlow {
        val original = flow.nodes.single()
        return flow.copy(nodes = listOf(original.copy(config = original.config + (key to value))))
    }

    @Test fun rejectsMismatchedByteSizeMetadata() {
        val flow = withArchiveConfig(importedFlow(), "byteSize", "999")
        assertTrue(runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun rejectsMismatchedVersionMetadata() {
        val flow = withArchiveConfig(importedFlow(), "automateVersion", "115")
        assertTrue(runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun rejectsMismatchedObjectCountMetadata() {
        val flow = withArchiveConfig(importedFlow(), "blockCount", "2")
        assertTrue(runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun rejectsMismatchedNextStatementIdMetadata() {
        val flow = withArchiveConfig(importedFlow(), "nextStatementId", "999")
        assertTrue(runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun rejectsInvalidBase64ArchiveData() {
        val flow = withArchiveConfig(importedFlow(), "rawBase64", "not-base64%%%")
        assertTrue(runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun generatesFloFilenameFromFlowNameAndVersion() {
        assertEquals("Portal_test_v114.flo", AutomateFloArchive.suggestedFilename(importedFlow()))
    }
}
