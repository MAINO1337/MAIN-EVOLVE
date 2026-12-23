package com.maino.evolve.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AutomationFlowCodecTest {
    @Test fun roundTripsNativeFlow() {
        val start = AutomationNode(type = AutomationBlockType.WIFI_DISCONNECTED)
        val wait = AutomationNode(type = AutomationBlockType.WAIT, config = mapOf("durationMs" to "1000"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val original = AutomationFlow(
            name = "Wi-Fi helper",
            nodes = listOf(start, wait, end),
            connections = listOf(
                AutomationConnection(start.id, "NEXT", wait.id),
                AutomationConnection(wait.id, "NEXT", end.id)
            ),
            variables = mapOf("attempts" to "0"),
            constraints = listOf("ONLY_WHEN_WIFI_ENABLED")
        )
        val decoded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(original))
        assertEquals(original.id, decoded.id)
        assertEquals(original.name, decoded.name)
        assertEquals(original.nodes.map { it.copy(sourceJson = null, sourceConfigJson = null) }, decoded.nodes.map { it.copy(sourceJson = null, sourceConfigJson = null) })
        assertEquals(original.connections.map { it.copy(sourceJson = null) }, decoded.connections.map { it.copy(sourceJson = null) })
        assertEquals(original.variables, decoded.variables)
        assertEquals(original.constraints, decoded.constraints)
        val encoded = AutomationFlowCodec.encode(decoded)
        assertEquals(encoded, AutomationFlowCodec.encode(AutomationFlowCodec.decode(encoded)))
    }

    @Test fun migratesLegacyStepLists() {
        val flow = AutomationFlowCodec.decode("TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND")
        assertEquals(4, flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, flow.nodes.first().type)
        assertEquals(AutomationBlockType.END, flow.nodes.last().type)
        assertEquals(3, flow.connections.size)
    }

    @Test fun rejectsNativeGraphsAboveBlockLimit() {
        val nodes = (0..AutomationFlowCodec.MAX_BLOCKS).joinToString(",") { index ->
            """{"id":"n$index","type":"TRIGGER"}"""
        }
        val json = """{"format":"MAINO_FLOW","version":1,"name":"large","nodes":[$nodes]}"""
        val error = runCatching { AutomationFlowCodec.decode(json) }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test fun bingoNightCompatibilityFixturePreservesUnknownGraphData() {
        val raw = """
            {
              "format":"MAINO_FLOW","version":1,"id":"fixture","name":"BingoNight",
              "vendorMetadata":{"schema":"vendor-7","flags":[1,true,{"x":"y"}]},
              "vendorLabel":"keep me",
              "nodes":[
                {"id":"start","type":"TRIGGER","title":"Start","config":{"enabled":true,"threshold":7}},
                {"id":"vendor-block","type":"AUTOMATE_RANDOM_BLOCK","title":"Vendor block",
                 "config":{"options":[1,2,3],"settings":{"mode":"safe"}},
                 "vendorPayload":{"opaque":true,"items":["a","b"]}}
              ],
              "connections":[{"from":"start","port":"NEXT","to":"vendor-block","wireId":42}],
              "variables":{"attempts":0,"settings":{"retry":true}},
              "constraints":["LOCAL_ONLY"]
            }
        """.trimIndent()

        val decoded = AutomationFlowCodec.decode(raw)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, decoded.nodes[1].type)
        val encoded = JSONObject(AutomationFlowCodec.encode(decoded))
        val opaque = encoded.getJSONArray("nodes").getJSONObject(1)
        assertEquals("AUTOMATE_RANDOM_BLOCK", opaque.getString("type"))
        assertEquals(1, opaque.getJSONObject("config").getJSONArray("options").getInt(0))
        assertTrue(opaque.getJSONObject("vendorPayload").getBoolean("opaque"))
        assertEquals(42, encoded.getJSONArray("connections").getJSONObject(0).getInt("wireId"))
        assertEquals("vendor-7", encoded.getJSONObject("vendorMetadata").getString("schema"))
        assertEquals("keep me", encoded.getString("vendorLabel"))
        assertEquals(0, encoded.getJSONObject("variables").getInt("attempts"))
        assertTrue(encoded.getJSONObject("variables").getJSONObject("settings").getBoolean("retry"))
    }

    @Test fun editingKnownConfigKeepsUnknownNodeAndRootFields() {
        val raw = """
            {"format":"MAINO_FLOW","version":1,"name":"editable",
             "futureRoot":{"retained":true},
             "nodes":[{"id":"start","type":"TRIGGER","title":"Start","config":{"enabled":true},
                       "futureNode":{"retained":true}}]}
        """.trimIndent()
        val decoded = AutomationFlowCodec.decode(raw)
        val edited = decoded.copy(nodes = decoded.nodes.map {
            it.copy(config = mapOf("enabled" to "false"))
        })
        val encoded = JSONObject(AutomationFlowCodec.encode(edited))
        val node = encoded.getJSONArray("nodes").getJSONObject(0)
        assertEquals("false", node.getJSONObject("config").getString("enabled"))
        assertTrue(node.getJSONObject("futureNode").getBoolean("retained"))
        assertTrue(encoded.getJSONObject("futureRoot").getBoolean("retained"))
    }

    @Test fun rejectsUnknownNativeFormat() {
        val error = runCatching { AutomationFlowCodec.decode("""{"format":"NOT_MAINS"}""") }.exceptionOrNull()
        assertNotNull(error)
    }
    @Test fun editingOneVariablePreservesUntouchedTypedVariableValues() {
        val raw = """{"format":"MAINO_FLOW","version":1,"name":"typed vars","nodes":[{"id":"t","type":"TRIGGER"}],"variables":{"counter":0,"flags":{"enabled":true},"label":"original"}}"""
        val decoded = AutomationFlowCodec.decode(raw)
        val edited = decoded.copy(variables = decoded.variables + ("label" to "updated"))
        val variables = JSONObject(AutomationFlowCodec.encode(edited)).getJSONObject("variables")
        assertEquals(0, variables.getInt("counter"))
        assertTrue(variables.getJSONObject("flags").getBoolean("enabled"))
        assertEquals("updated", variables.getString("label"))
    }

    @Test fun rejectsEncodingMoreThan250Variables() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val flow = AutomationFlow(
            name = "Too many variables",
            nodes = listOf(trigger),
            variables = (1..251).associate { "v$it" to it.toString() }
        )
        assertTrue(runCatching { AutomationFlowCodec.encode(flow) }.isFailure)
    }

}
