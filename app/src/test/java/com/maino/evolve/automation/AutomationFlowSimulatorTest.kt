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

    @Test fun selectsMatchingTriggerWhenFlowHasMultipleTriggers() {
        val wifiConnected = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val wifiDisconnected = AutomationNode(type = AutomationBlockType.WIFI_DISCONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Multiple trigger paths",
            nodes = listOf(wifiConnected, wifiDisconnected, end),
            connections = listOf(
                AutomationConnection(wifiConnected.id, "NEXT", end.id),
                AutomationConnection(wifiDisconnected.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "WIFI_DISCONNECTED")
        assertTrue(result.completed)
        assertTrue(result.trace.first().contains("WIFI_DISCONNECTED"))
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

    @Test fun evaluatesStringEqualityInBranchExpression() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "network == WIFI"))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Expression equality",
            nodes = listOf(trigger, branch, yes, no),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id),
                AutomationConnection(yes.id, "NEXT", no.id)
            )
        )
        val result = simulator.run(flow, "MANUAL", VirtualDeviceState(variables = mapOf("network" to "WIFI")))
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
    }

    @Test fun evaluatesNumericThresholdInBranchExpression() {
        assertTrue(AutomationExpressionEvaluator.evaluate("battery <= 20", mapOf("battery" to "15"))!!)
        assertFalse(AutomationExpressionEvaluator.evaluate("battery > 20", mapOf("battery" to "15"))!!)
    }

    @Test fun unresolvedBranchVariableFailsClosed() {
        assertNull(AutomationExpressionEvaluator.evaluate("missing == WIFI", emptyMap()))
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "missing == WIFI"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Unresolved condition",
            nodes = listOf(trigger, branch, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", end.id),
                AutomationConnection(branch.id, "NO", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertFalse(result.completed)
        assertEquals("Condition could not be evaluated safely.", result.blockedReason)
    }
    @Test fun simulatesDecodedNativeGraphInsteadOfSerializedJsonLines() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.WIFI_DISCONNECTED)
        val log = AutomationNode(id = "l", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val original = AutomationFlow(
            id = "native-offline",
            name = "Native offline flow",
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "l"),
                AutomationConnection("l", "NEXT", "e")
            )
        )
        val decoded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(original))
        val result = simulator.run(decoded, "WIFI_DISCONNECTED")
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedLogEntries)
    }

    @Test fun matchesTriggerUsingEventTypeConfigFromNativeFlows() {
        val trigger = AutomationNode(
            id = "t",
            type = AutomationBlockType.TRIGGER,
            config = mapOf("eventType" to "NETWORK_LOST")
        )
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Event type trigger",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection("t", "NEXT", "e"))
        )
        assertTrue(simulator.run(flow, "NETWORK_LOST").completed)
        assertFalse(simulator.run(flow, "POWER_CONNECTED").completed)
    }


    @Test fun boundedLoopExecutesBodyExactlyConfiguredTimes() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(id = "loop", type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "3"))
        val body = AutomationNode(id = "body", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Bounded loop",
            nodes = listOf(trigger, loop, body, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "loop"),
                AutomationConnection("loop", "NEXT", "body"),
                AutomationConnection("body", "NEXT", "loop"),
                AutomationConnection("loop", "ERROR", "end")
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertTrue(result.completed)
        assertEquals(3, result.finalState.simulatedLogEntries)
        assertTrue(result.trace.any { it == "LOOP iteration 4 / 3" })
    }

    @Test fun simulationStopsWhenGlobalStepBudgetIsExhausted() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(id = "loop", type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "100"))
        val body = AutomationNode(id = "body", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Step budget",
            nodes = listOf(trigger, loop, body, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "loop"),
                AutomationConnection("loop", "NEXT", "body"),
                AutomationConnection("body", "NEXT", "loop"),
                AutomationConnection("loop", "ERROR", "end")
            )
        )
        val result = AutomationFlowSimulator(maxSteps = 5).run(flow, "MANUAL")
        assertFalse(result.completed)
        assertEquals("Maximum simulation steps exceeded.", result.blockedReason)
    }

    @Test fun opaqueImportedBlocksFailClosedWithoutChangingState() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val opaque = AutomationNode(id = "opaque", type = AutomationBlockType.OPAQUE_IMPORTED, title = "Unknown imported action")
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Unknown imported block",
            nodes = listOf(trigger, opaque, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "opaque"),
                AutomationConnection("opaque", "NEXT", "end")
            )
        )
        val initial = VirtualDeviceState(batteryPercent = 42, variables = mapOf("safe" to "unchanged"))
        val result = simulator.run(flow, "MANUAL", initial)
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("not decoded"))
        assertEquals(initial, result.finalState)
    }

    @Test fun setVariableChangesOnlyVirtualStateAndCanBeReadByBranch() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(id = "set", type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "mode", "value" to "quiet"))
        val branch = AutomationNode(id = "branch", type = AutomationBlockType.BRANCH, config = mapOf("expression" to "mode == quiet"))
        val log = AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Virtual variable",
            nodes = listOf(trigger, set, branch, log, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "set"),
                AutomationConnection("set", "NEXT", "branch"),
                AutomationConnection("branch", "YES", "log"),
                AutomationConnection("branch", "NO", "end"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
        val initial = VirtualDeviceState()
        val result = simulator.run(flow, "MANUAL", initial)
        assertTrue(result.completed)
        assertEquals("quiet", result.finalState.variables["mode"])
        assertEquals(1, result.finalState.simulatedLogEntries)
        assertTrue(initial.variables.isEmpty())
    }

    @Test fun validatorFailurePreventsAnySimulationMutation() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val flow = AutomationFlow(
            name = "Invalid output",
            nodes = listOf(trigger),
            connections = listOf(AutomationConnection("t", "INVALID", "missing"))
        )
        val initial = VirtualDeviceState(networkAvailable = false, batteryPercent = 13)
        val result = simulator.run(flow, "MANUAL", initial)
        assertFalse(result.completed)
        assertEquals("Flow validation failed.", result.blockedReason)
        assertEquals(initial, result.finalState)
    }

}
