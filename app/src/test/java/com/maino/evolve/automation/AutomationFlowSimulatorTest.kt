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

    @Test fun blocksGenericActionWithoutKnownSimulationSemantics() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.ACTION, title = "Unclassified action")
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Unknown action",
            nodes = listOf(trigger, action, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", action.id),
                AutomationConnection(action.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("no explicitly supported simulator implementation"))
    }

    @Test fun rejectsOutOfRangeVirtualBatteryStateBeforeRunning() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid state",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        val invalid = VirtualDeviceState(batteryPercent = 101)
        val result = simulator.run(flow, "MANUAL", invalid)
        assertFalse(result.completed)
        assertEquals(invalid, result.finalState)
        assertTrue(result.blockedReason.orEmpty().contains("0–100"))
    }

    @Test fun rejectsNegativeSimulationLogCount() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid log count",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(simulatedLogEntries = -1))
        assertFalse(result.completed)
        assertEquals(-1, result.finalState.simulatedLogEntries)
    }

    @Test fun rejectsUnboundedSimulatorStepBudgetAtConstruction() {
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 0) }.isFailure)
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 5_001) }.isFailure)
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
}
