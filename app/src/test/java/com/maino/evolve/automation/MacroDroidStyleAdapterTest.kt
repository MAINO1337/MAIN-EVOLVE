package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class MacroDroidStyleAdapterTest {
    @Test fun mapsTriggerActionsAndConstraints() {
        val flow = MacroDroidStyleAdapter.importMacroJson(
            """{"name":"WiFi repair","trigger":"WIFI_DISCONNECTED","actions":[{"type":"WAIT","durationMs":"5000"},{"type":"LOG_EVENT","message":"retry"}],"constraints":[{"type":"CHECK_CHARGING","required":"true"}]}"""
        )
        assertEquals("WiFi repair", flow.name)
        assertEquals(AutomationBlockType.WIFI_DISCONNECTED, flow.nodes.first().type)
        assertTrue(flow.nodes.any { it.type == AutomationBlockType.WAIT })
        assertTrue(flow.nodes.any { it.type == AutomationBlockType.CHECK_CHARGING })
        val charging = flow.nodes.single { it.type == AutomationBlockType.CHECK_CHARGING }
        val wait = flow.nodes.single { it.type == AutomationBlockType.WAIT }
        val log = flow.nodes.single { it.type == AutomationBlockType.LOG_EVENT }
        val end = flow.nodes.single { it.type == AutomationBlockType.END }
        assertTrue(flow.connections.any { it.fromNodeId == charging.id && it.fromPort == "YES" && it.toNodeId == wait.id })
        assertTrue(flow.connections.any { it.fromNodeId == wait.id && it.fromPort == "NEXT" && it.toNodeId == log.id })
        assertTrue(flow.connections.any { it.fromNodeId == charging.id && it.fromPort == "NO" && it.toNodeId == end.id })
        assertTrue(AutomationFlowValidator().validate(flow).valid)
        val simulator = AutomationFlowSimulator()
        val allowed = simulator.run(flow, "WIFI_DISCONNECTED", VirtualDeviceState(charging = true))
        val blocked = simulator.run(flow, "WIFI_DISCONNECTED", VirtualDeviceState(charging = false))
        assertTrue(allowed.completed)
        assertEquals(1, allowed.finalState.simulatedLogEntries)
        assertTrue(blocked.completed)
        assertEquals(0, blocked.finalState.simulatedLogEntries)
    }

    @Test fun v2InterchangeRoundTripsTheCanonicalGraphLosslessly() {
        val flow = AutomationFlow(
            id = "round-trip",
            name = "Branching macro",
            nodes = listOf(
                AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER, config = mapOf("event" to "MANUAL")),
                AutomationNode(id = "condition", type = AutomationBlockType.CONDITION, config = mapOf("expression" to "batteryLevel > 20")),
                AutomationNode(id = "yes", type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "yes")),
                AutomationNode(id = "no", type = AutomationBlockType.OPAQUE_IMPORTED, config = mapOf("raw" to "keep"))
            ),
            connections = listOf(
                AutomationConnection("trigger", "NEXT", "condition"),
                AutomationConnection("condition", "YES", "yes"),
                AutomationConnection("condition", "NO", "no")
            ),
            variables = mapOf("count" to "0"),
            constraints = listOf("maxSteps=30"),
            sourceFormat = "LLAMALAB_FLO_PARTIAL",
            sourceVersion = "114",
            sourcePayloadBase64 = "AAECAw=="
        )
        val exported = MacroDroidStyleAdapter.exportMacroJson(flow)
        val restored = MacroDroidStyleAdapter.importMacroJson(exported)
        assertEquals(flow, restored)
    }

    @Test fun unknownThirdPartyMacroActionsRemainOpaqueAndInert() {
        val imported = MacroDroidStyleAdapter.importMacroJson(
            """{"name":"Unknown action","trigger":"MANUAL","actions":[{"type":"SEND_SMS_SECRET","name":"Send SMS","recipient":"123"}]}"""
        )
        val opaque = imported.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("SEND_SMS_SECRET", opaque.config["sourceMacroType"])
        assertTrue(opaque.config["rawMacroItem"]!!.contains("recipient"))
    }

    @Test fun exportsMacroInterchange() {
        val flow = AutomationFlow(
            name = "Battery alert",
            nodes = listOf(
                AutomationNode(type = AutomationBlockType.BATTERY_CHANGED, config = mapOf("sourceTrigger" to "BATTERY")),
                AutomationNode(type = AutomationBlockType.SHOW_NOTIFICATION),
                AutomationNode(type = AutomationBlockType.END)
            )
        )
        val json = MacroDroidStyleAdapter.exportMacroJson(flow)
        assertTrue(json.contains("MAINO_MACRO_INTERCHANGE"))
        assertTrue(json.contains("BATTERY"))
        assertTrue(json.contains("\"mainoFlow\""))
        assertTrue(json.contains("\"version\": 2"))
    }
}
