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

    @Test fun simulatesImportedArrayAndDictionaryOperations() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val add = AutomationNode(type = AutomationBlockType.ARRAY_ADD, config = mapOf(
            "arrayName" to "items", "index" to "0", "value" to "alpha"
        ))
        val put = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "settings", "key" to "mode", "value" to "quiet"
        ))
        val remove = AutomationNode(type = AutomationBlockType.ARRAY_REMOVE, config = mapOf(
            "arrayName" to "items", "index" to "0", "oldValueVariable" to "removed"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Collection simulation",
            nodes = listOf(trigger, add, put, remove, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", add.id),
                AutomationConnection(add.id, "NEXT", put.id),
                AutomationConnection(put.id, "NEXT", remove.id),
                AutomationConnection(remove.id, "NEXT", end.id)
            )
        )
        val result = simulator.run(flow, "MANUAL")
        assertTrue(result.completed)
        assertEquals(emptyList<String>(), result.finalState.arrays["items"])
        assertEquals("alpha", result.finalState.variables["removed"])
        assertEquals("quiet", result.finalState.dictionaries["settings"]?.get("mode"))
    }

    @Test fun blocksEveryRealWorldActionTypeInsideSandbox() {
        val blockedTypes = listOf(
            AutomationBlockType.OPEN_URL,
            AutomationBlockType.DIAL_NUMBER,
            AutomationBlockType.SHARE_TEXT,
            AutomationBlockType.SET_VOLUME,
            AutomationBlockType.VIBRATE,
            AutomationBlockType.SET_SCREEN_BRIGHTNESS,
            AutomationBlockType.SHELL_COMMAND
        )
        blockedTypes.forEach { type ->
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val action = AutomationNode(type = type)
            val end = AutomationNode(type = AutomationBlockType.END)
            val flow = AutomationFlow(
                name = "Sandbox action block",
                nodes = listOf(trigger, action, end),
                connections = listOf(
                    AutomationConnection(trigger.id, "NEXT", action.id),
                    AutomationConnection(action.id, "NEXT", end.id)
                )
            )
            val result = simulator.run(flow, "MANUAL")
            assertFalse("$type must be blocked in simulation", result.completed)
            assertNotNull(result.blockedReason)
        }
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
