package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomationFlowCodecTest {
    @Test fun legacyStepDecodingUsesStableNodeIds() {
        val first = AutomationFlowCodec.fromLegacySteps("TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND")
        val second = AutomationFlowCodec.fromLegacySteps("TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND")
        assertEquals(first.nodes.map { it.id }, second.nodes.map { it.id })
        assertEquals(first.connections, second.connections)
    }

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
        assertEquals(original, decoded)
    }

    @Test fun migratesLegacyStepLists() {
        val flow = AutomationFlowCodec.decode("TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND")
        assertEquals(4, flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, flow.nodes.first().type)
        assertEquals(AutomationBlockType.END, flow.nodes.last().type)
        assertEquals(3, flow.connections.size)
    }

    @Test fun rejectsUnknownNativeFormat() {
        val error = runCatching { AutomationFlowCodec.decode("{\"format\":\"NOT_MAINS\"}") }.exceptionOrNull()
        assertNotNull(error)
    }
}
