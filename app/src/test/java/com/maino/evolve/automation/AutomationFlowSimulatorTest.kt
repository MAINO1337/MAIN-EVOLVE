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
            name = "Offline record",
            nodes = listOf(trigger, log, end),
            connections = listOf(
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
            name = "Branch test",
            nodes = listOf(trigger, check, yes, no),
            connections = listOf(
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
            name = "No side effects",
            nodes = listOf(trigger, shell, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", shell.id), AutomationConnection(shell.id, "NEXT", end.id))
        )
        val result = simulator.run(flow, "MANUAL")
        assertFalse(result.completed)
        assertNotNull(result.blockedReason)
    }

    @Test fun rejectsTriggerMismatch() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Mismatch",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        assertFalse(simulator.run(flow, "WIFI_DISCONNECTED").completed)
    }

    @Test fun rejectsInvalidBatteryStateBeforeExecutingFlow() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(
            name = "Invalid state",
            nodes = listOf(trigger, log),
            connections = listOf(AutomationConnection(trigger.id, toNodeId = log.id))
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 101))
        assertFalse(result.completed)
        assertEquals(0, result.finalState.simulatedLogEntries)
        assertTrue(result.blockedReason.orEmpty().contains("Battery percentage"))
    }

    @Test fun rejectsOversizedVirtualState() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val flow = AutomationFlow(name = "State bound", nodes = listOf(trigger))
        val oversized = VirtualDeviceState(wifiSsid = "s".repeat(257))
        val result = simulator.run(flow, "MANUAL", oversized)
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("Wi-Fi name"))
    }

    @Test fun rejectsUnsafeStepBudgetAtConstruction() {
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 0) }.isFailure)
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 5001) }.isFailure)
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 5000) }.isSuccess)
    }
}
