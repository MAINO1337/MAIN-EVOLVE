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
        assertEquals(flow.nodes.size - 1, flow.connections.size)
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
    }
}
