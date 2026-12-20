package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomateJsonCompatibilityAdapterTest {
    private val json = """
        {
          "formatVersion": 3,
          "title": "Boot Check",
          "blocks": [
            {"id":"b1","type":"flowBegin","label":"Start"},
            {"id":"b2","type":"delay","config":{"duration":5}},
            {"id":"b3","type":"wifiSetState","config":{"enable":false}}
          ],
          "connections": [
            {"fromBlockId":"b1","toBlockId":"b2","branch":"OK"},
            {"fromBlockId":"b2","toBlockId":"b3","branch":"OK"}
          ]
        }
    """.trimIndent()

    @Test fun mapsVerifiedStarterBlocksAndQuarantinesUnsupported() {
        val imported = AutomateJsonCompatibilityAdapter().import(json)
        assertEquals(3, imported.flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, imported.flow.nodes[0].type)
        assertEquals("5000", imported.flow.nodes[1].config["durationMs"])
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, imported.flow.nodes[2].type)
        assertTrue(imported.requiresAcknowledgement)
        assertFalse(imported.mayRunInSandbox(acknowledged = false))
        assertFalse(imported.mayRunInSandbox(acknowledged = true))
        assertEquals("wifiSetState", imported.flow.nodes[2].config["unmappedType"])
    }

    @Test fun quarantinesRecognizedActionsWithoutExactSemanticParity() {
        val raw = """{"blocks":[{"id":"start","type":"flowBegin"},{"id":"toast","type":"toastShow","config":{"message":"hello","gravity":"TOP"}},{"id":"launch","type":"appStart","config":{"packageName":"example.app","flags":7}}],"connections":[{"fromBlockId":"start","toBlockId":"toast"},{"fromBlockId":"toast","toBlockId":"launch"}]}"""
        val imported = AutomateJsonCompatibilityAdapter().import(raw)
        val toast = imported.flow.nodes.first { it.id == "toast" }
        val launch = imported.flow.nodes.first { it.id == "launch" }
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, toast.type)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, launch.type)
        assertEquals("toastShow", toast.config["unmappedType"])
        assertEquals("appStart", launch.config["unmappedType"])
        assertTrue(imported.diagnostics.any { it.code == "KNOWN_BLOCK_SEMANTICS_UNVERIFIED" && it.blockId == "toast" })
        assertTrue(imported.diagnostics.any { it.code == "KNOWN_BLOCK_SEMANTICS_UNVERIFIED" && it.blockId == "launch" })
        assertFalse(imported.mayRunInSandbox(acknowledged = true))
    }

    @Test fun retainsOriginalSourceAndReportsVersion() {
        val imported = AutomateJsonCompatibilityAdapter().import(json)
        assertEquals(3, imported.sourceVersion)
        assertEquals(json, imported.originalJson)
        assertEquals("LLAMALAB_AUTOMATE_JSON_INTERCHANGE", imported.flow.sourceFormat)
        assertEquals(json, imported.flow.sourcePayload)
        val savedAndReloaded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(imported.flow))
        assertEquals(json, savedAndReloaded.sourcePayload)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDanglingConnections() {
        val invalid = """{"formatVersion":3,"blocks":[{"id":"start","type":"flowBegin"}],"connections":[{"fromBlockId":"start","toBlockId":"missing"}]}"""
        AutomateJsonCompatibilityAdapter().import(invalid)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateIds() {
        val invalid = """{"blocks":[{"id":"same","type":"flowBegin"},{"id":"same","type":"delay"}]}"""
        AutomateJsonCompatibilityAdapter().import(invalid)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyBlockList() {
        AutomateJsonCompatibilityAdapter().import("""{"blocks":[]}""")
    }

    @Test fun rejectsMissingOrInvalidDelayDurationsInsteadOfDefaultingToZero() {
        val invalidConfigs = listOf(
            "{}",
            """{"duration":"not-a-number"}""",
            """{"duration":-1}""",
            """{"duration":1e309}""",
            """{"duration":1e100}"""
        )
        invalidConfigs.forEach { config ->
            val invalid = """{"blocks":[{"id":"start","type":"flowBegin"},{"id":"wait","type":"delay","config":$config}],"connections":[{"fromBlockId":"start","toBlockId":"wait"}]}"""
            assertThrows(IllegalArgumentException::class.java) {
                AutomateJsonCompatibilityAdapter().import(invalid)
            }
        }
    }

    @Test fun rejectsNonObjectBlockConfiguration() {
        val invalid = """{"blocks":[{"id":"start","type":"flowBegin","config":["not","an","object"]}]}"""
        assertThrows(IllegalArgumentException::class.java) {
            AutomateJsonCompatibilityAdapter().import(invalid)
        }
    }

    @Test fun rejectsCoercedBlockIdentifiersAndTypes() {
        listOf(
            """{"blocks":[{"id":123,"type":"flowBegin"}]}""",
            """{"blocks":[{"id":"start","type":42}]}"""
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                AutomateJsonCompatibilityAdapter().import(invalid)
            }
        }
    }

    @Test fun rejectsMalformedConnectionsVariablesAndVersionMetadata() {
        listOf(
            """{"blocks":[{"id":"start","type":"flowBegin"}],"connections":"invalid"}""",
            """{"blocks":[{"id":"start","type":"flowBegin"}],"variables":["not","an","object"]}""",
            """{"blocks":[{"id":"start","type":"flowBegin"}],"formatVersion":"3"}""",
            """{"blocks":[{"id":"start","type":"flowBegin"}],"formatVersion":-1}""",
            """{"blocks":[{"id":"start","type":"flowBegin"}],"connections":[{"fromBlockId":1,"toBlockId":"start"}]}"""
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                AutomateJsonCompatibilityAdapter().import(invalid)
            }
        }
    }


    @Test fun rejectsCoercedFlowAndBlockLabels() {
        listOf(
            """{"id":7,"blocks":[{"id":"start","type":"flowBegin"}]}""",
            """{"title":false,"blocks":[{"id":"start","type":"flowBegin"}]}""",
            """{"blocks":[{"id":"start","type":"flowBegin","label":123}]}"""
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                AutomateJsonCompatibilityAdapter().import(invalid)
            }
        }
    }

    @Test fun preservesOriginalConnectorLabelsWhenNormalizingBranches() {
        val raw = """{"blocks":[{"id":"start","type":"flowBegin"},{"id":"wait","type":"delay","config":{"duration":1}}],"connections":[{"fromBlockId":"start","toBlockId":"wait","branch":"CUSTOM_SUCCESS"}]}"""
        val imported = AutomateJsonCompatibilityAdapter().import(raw)
        val edge = imported.flow.connections.single()
        assertEquals("NEXT", edge.fromPort)
        assertEquals("CUSTOM_SUCCESS", edge.sourceBranch)
        assertTrue(imported.diagnostics.any { it.code == "UNKNOWN_BRANCH" })
        val decoded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(imported.flow))
        assertEquals("CUSTOM_SUCCESS", decoded.connections.single().sourceBranch)
    }
}
