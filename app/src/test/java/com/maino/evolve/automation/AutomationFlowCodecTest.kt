package com.maino.evolve.automation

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
                AutomationConnection(start.id, "NEXT", wait.id, "onComplete"),
                AutomationConnection(wait.id, "NEXT", end.id)
            ),
            variables = mapOf("attempts" to "0"),
            constraints = listOf("ONLY_WHEN_WIFI_ENABLED"),
            sourcePayloadBase64 = "b3JpZ2luYWwtZmxvLWJ5dGVz"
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

    @Test fun rejectsNativeGraphsAboveBlockLimit() {
        val nodes = (0..AutomationFlowCodec.MAX_BLOCKS).joinToString(",") { index ->
            "{\"id\":\"n$index\",\"type\":\"TRIGGER\"}"
        }
        val json = "{\"format\":\"MAINO_FLOW\",\"version\":1,\"name\":\"large\",\"nodes\":[$nodes]}"
        val error = runCatching { AutomationFlowCodec.decode(json) }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test fun rejectsUnknownNativeFormat() {
        val error = runCatching { AutomationFlowCodec.decode("{\"format\":\"NOT_MAINS\"}") }.exceptionOrNull()
        assertNotNull(error)
    }
}
