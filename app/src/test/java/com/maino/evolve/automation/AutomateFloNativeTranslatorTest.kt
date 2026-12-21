package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateFloNativeTranslatorTest {
    @Test
    fun translatesSupportedBlocksAndPreservesBranchConnections() {
        val blocks = listOf(
            AutomateFloBlockSummary(1, 1072, "Flow beginning", 0, 0, emptyMap(), mapOf("onComplete" to 2)),
            AutomateFloBlockSummary(2, 1146, "Wi-Fi network connected?", 1, 0,
                mapOf("ssid" to "Workshop"), mapOf("onPositive" to 3, "onNegative" to 4)),
            AutomateFloBlockSummary(3, 1046, "Delay", 2, 0,
                mapOf("durationSeconds" to "2.5"), mapOf("onComplete" to 4)),
            AutomateFloBlockSummary(4, 1120, "Show toast", 3, 0,
                mapOf("message" to "Done"), emptyMap())
        )
        val result = AutomateFloNativeTranslator.translate("Test import", blocks, 114, "YWJj")

        assertEquals(3, result.convertedCount)
        assertEquals(1, result.opaqueCount)
        assertEquals(4, result.flow.nodes.size)
        assertEquals(4, result.flow.connections.size)
        assertEquals(AutomationBlockType.CHECK_WIFI_SSID, result.flow.nodes[1].type)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, result.flow.nodes[3].type)
        assertEquals("Workshop", result.flow.nodes[1].config["ssid"])
        assertEquals("2500", result.flow.nodes[2].config["durationMs"])
        assertEquals("Done", result.flow.nodes[3].config["message"])
        assertTrue(result.flow.connections.any { it.fromPort == "YES" })
        assertTrue(result.flow.connections.any { it.fromPort == "NO" })
        assertEquals("LLAMALAB_FLO_TRANSLATED_V114", result.flow.sourceFormat)
        assertTrue(result.flow.sourceExtensions.containsKey("originalFloBase64"))
    }

    @Test
    fun unknownSemanticsRemainOpaqueAndAreNeverGuessed() {
        val blocks = listOf(
            AutomateFloBlockSummary(9, 1201, "Car mode enabled?", 0, 0,
                mapOf("continuity" to "true"), emptyMap())
        )
        val result = AutomateFloNativeTranslator.translate("Unknown", blocks, 114, "YWJj")

        assertEquals(0, result.convertedCount)
        assertEquals(1, result.opaqueCount)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, result.flow.nodes.single().type)
        assertEquals("OPAQUE_UNMAPPED", result.flow.nodes.single().config["translationStatus"])
        assertFalse(result.warnings.isEmpty())
    }

    @Test
    fun rejectsDuplicateStatementIdsAndEmptyGraphs() {
        val duplicate = listOf(
            AutomateFloBlockSummary(1, 1072, "Flow beginning", 0, 0, emptyMap(), emptyMap()),
            AutomateFloBlockSummary(1, 1046, "Delay", 0, 1, emptyMap(), emptyMap())
        )
        assertTrue(runCatching {
            AutomateFloNativeTranslator.translate("Bad", duplicate, 114, "YWJj")
        }.isFailure)
        assertTrue(runCatching {
            AutomateFloNativeTranslator.translate("Empty", emptyList(), 114, "YWJj")
        }.isFailure)
    }

    @Test
    fun omitsDanglingEdgesAndReportsThem() {
        val result = AutomateFloNativeTranslator.translate(
            "Dangling",
            listOf(AutomateFloBlockSummary(1, 1072, "Flow beginning", 0, 0,
                emptyMap(), mapOf("onComplete" to 999))),
            114,
            "YWJj"
        )
        assertTrue(result.flow.connections.isEmpty())
        assertTrue(result.warnings.any { it.contains("missing statement 999") })
    }
}
