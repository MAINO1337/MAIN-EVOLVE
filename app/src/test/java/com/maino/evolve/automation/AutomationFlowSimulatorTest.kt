package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomationFlowSimulatorTest {
    private val simulator = AutomationFlowSimulator()

    @Test fun simulatesSafeFlowWithoutChangingRealDeviceState() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_DISCONNECTED)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "Offline record",
            listOf(trigger, log, end),
            listOf(
                AutomationConnection(trigger.id, "NEXT", log.id),
                AutomationConnection(log.id, "NEXT", end.id)
            )
        )
        val original = VirtualDeviceState(networkAvailable = false)
        val result = simulator.run(flow, "WIFI_DISCONNECTED", original)
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
        assertEquals(0, original.simulatedLogEntries)
    }

    @Test fun followsConditionNoConnector() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val check = AutomationNode(type = AutomationBlockType.CHECK_NETWORK)
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "Branch test",
            listOf(trigger, check, yes, no),
            listOf(
                AutomationConnection(trigger.id, "NEXT", check.id),
                AutomationConnection(check.id, "YES", yes.id),
                AutomationConnection(check.id, "NO", no.id),
                AutomationConnection(yes.id, "NEXT", no.id)
            )
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(networkAvailable = false))
        assertTrue(result.completed)
        assertEquals(0, result.finalState.simulatedLogEntries)
        assertTrue(result.trace.any { it == "CHECK_NETWORK=false" })
    }

    @Test fun blocksExternalActionsInSandbox() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val shell = AutomationNode(type = AutomationBlockType.SHELL_COMMAND, config = mapOf("command" to "id"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "No side effects",
            listOf(trigger, shell, end),
            listOf(AutomationConnection(trigger.id, "NEXT", shell.id), AutomationConnection(shell.id, "NEXT", end.id))
        )
        val result = simulator.run(flow, "MANUAL")
        assertFalse(result.completed)
        assertNotNull(result.blockedReason)
    }

    @Test fun rejectsTriggerMismatch() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("Mismatch", listOf(trigger, end), listOf(AutomationConnection(trigger.id, "NEXT", end.id)))
        assertFalse(simulator.run(flow, "WIFI_DISCONNECTED").completed)
    }
}
