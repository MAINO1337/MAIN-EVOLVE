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

    @Test fun selectsMatchingTriggerInMultiEntryGraph() {
        val wifi = AutomationNode(type = AutomationBlockType.WIFI_DISCONNECTED)
        val power = AutomationNode(type = AutomationBlockType.POWER_CONNECTED)
        val wifiEnd = AutomationNode(type = AutomationBlockType.END)
        val powerEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Multi-entry flow",
            nodes = listOf(wifi, power, wifiEnd, powerEnd),
            connections = listOf(
                AutomationConnection(wifi.id, "NEXT", wifiEnd.id),
                AutomationConnection(power.id, "NEXT", powerEnd.id)
            )
        )
        val result = simulator.run(flow, "POWER_CONNECTED")
        assertTrue(result.completed)
        assertTrue(result.trace.any { it.contains("POWER_CONNECTED") })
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
    @Test fun rejectsInvalidVirtualBatteryState() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid state",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 101))
        assertFalse(result.completed)
        assertEquals("Invalid virtual device state.", result.blockedReason)
    }

    @Test fun rejectsUnsafeSimulationStepBudgets() {
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 0) }.isFailure)
        assertTrue(runCatching { AutomationFlowSimulator(maxSteps = 10_001) }.isFailure)
    }

    @Test fun traceIdentifiesVirtualOnlyExecutionAndInputState() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Trace",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 42, wifiSsid = "Lab"))
        assertTrue(result.completed)
        assertTrue(result.trace.any { it.startsWith("SANDBOX ONLY:") })
        assertTrue(result.trace.any { it.contains("battery=42%") && it.contains("Lab") })
    }

    @Test fun evaluatesConfiguredBranchAgainstVirtualVariables() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "battery <= 20 && charging == false"))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(type = AutomationBlockType.END)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Battery branch",
            nodes = listOf(trigger, branch, yes, no, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id),
                AutomationConnection(yes.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(batteryPercent = 15, charging = false))
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
        assertTrue(result.trace.any { it.contains("battery <= 20 && charging == false => true") })
    }

    @Test fun blocksUnknownBranchVariablesInsteadOfSilentlyTakingNoPath() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "undefinedFlag == true"))
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Unknown variable",
            nodes = listOf(trigger, branch, yes, no),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id)
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("Unknown variable"))
    }

    @Test fun exposesVirtualDeviceAndFlowVariablesToConditions() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "battery <= 20 && charging == false && networkAvailable == true && wifiSsid == \"Lab\" && profile == \"quiet\""))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(type = AutomationBlockType.END)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Virtual context",
            nodes = listOf(trigger, branch, yes, no, end),
            variables = mapOf("profile" to "quiet"),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id),
                AutomationConnection(yes.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(
            batteryPercent = 15, charging = false, networkAvailable = true, wifiSsid = "Lab"
        ))
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
    }

    @Test fun runtimeVariablesOverrideFlowDefaultsButCannotSpoofDeviceState() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "battery == 15 && mode == \"active\""))
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val noEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Variable precedence",
            nodes = listOf(trigger, branch, yes, no, noEnd),
            variables = mapOf("mode" to "idle"),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id),
                AutomationConnection(no.id, "NEXT", noEnd.id)
            )
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(
            batteryPercent = 15, variables = mapOf("mode" to "active", "battery" to "1")
        ))
        assertTrue(result.completed)
        assertEquals(0, result.finalState.simulatedLogEntries)
    }

    @Test fun setVariableBlockOverridesFlowDefaultForLaterBranch() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "mode", "value" to "active"))
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "mode == \"active\""))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(type = AutomationBlockType.END)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Runtime variable update",
            nodes = listOf(trigger, set, branch, yes, no, end),
            variables = mapOf("mode" to "idle"),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", set.id),
                AutomationConnection(set.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id),
                AutomationConnection(yes.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
        assertEquals("active", result.finalState.variables["mode"])
    }


    @Test fun blocksGenericActionWithoutAnExecutionContract() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.ACTION, title = "Unspecified action")
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Undefined action",
            nodes = listOf(trigger, action, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", action.id),
                AutomationConnection(action.id, "NEXT", end.id)
            )
        )

        val result = simulator.run(flow, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("no execution contract"))
        assertTrue(result.trace.any { it.startsWith("BLOCKED:") })
    }

    @Test fun blocksDelayUntilUntilItsConditionContractIsImplemented() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val delay = AutomationNode(
            type = AutomationBlockType.DELAY_UNTIL,
            config = mapOf("expression" to "charging == true")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Wait for charging",
            nodes = listOf(trigger, delay, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", delay.id),
                AutomationConnection(delay.id, "NEXT", end.id)
            )
        )

        val result = simulator.run(flow, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("no deterministic sandbox condition contract"))
    }

}
