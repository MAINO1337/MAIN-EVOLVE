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

    @Test fun simulatesArraySetDictionaryRemoveAndLabel() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(type = AutomationBlockType.ARRAY_SET, config = mapOf(
            "arrayName" to "items", "index" to "1", "value" to "updated"
        ))
        val remove = AutomationNode(type = AutomationBlockType.DICTIONARY_REMOVE, config = mapOf(
            "dictionaryName" to "settings", "key" to "obsolete", "oldValueVariable" to "removedSetting"
        ))
        val label = AutomationNode(type = AutomationBlockType.LABEL, config = mapOf("label" to "checkpoint"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Collection mutation simulation",
            nodes = listOf(trigger, set, remove, label, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", set.id),
                AutomationConnection(set.id, "NEXT", remove.id),
                AutomationConnection(remove.id, "NEXT", label.id),
                AutomationConnection(label.id, "NEXT", end.id)
            )
        )
        val initial = VirtualDeviceState(
            arrays = mapOf("items" to listOf("first", "second")),
            dictionaries = mapOf("settings" to mapOf("obsolete" to "old-value"))
        )
        val result = simulator.run(flow, "MANUAL", initial)
        assertTrue(result.completed)
        assertEquals(listOf("first", "updated"), result.finalState.arrays["items"])
        assertFalse(result.finalState.dictionaries["settings"].orEmpty().containsKey("obsolete"))
        assertEquals("old-value", result.finalState.variables["removedSetting"])
        assertTrue(result.trace.contains("LABEL: checkpoint"))
    }

    @Test fun blocksEveryRealWorldActionTypeInsideSandbox() {
        val blockedTypes = listOf(
            AutomationBlockType.ACTION,
            AutomationBlockType.SHOW_NOTIFICATION,
            AutomationBlockType.OPEN_APP,
            AutomationBlockType.APP_KILL,
            AutomationBlockType.SET_WIFI_STATE,
            AutomationBlockType.SHOW_TOAST,
            AutomationBlockType.SET_BLUETOOTH_STATE,
            AutomationBlockType.SET_AIRPLANE_MODE_STATE,
            AutomationBlockType.HTTP_REQUEST,
            AutomationBlockType.SHELL_COMMAND,
            AutomationBlockType.OPEN_URL,
            AutomationBlockType.DIAL_NUMBER,
            AutomationBlockType.SHARE_TEXT,
            AutomationBlockType.SET_VOLUME,
            AutomationBlockType.VIBRATE,
            AutomationBlockType.SET_SCREEN_BRIGHTNESS,
            AutomationBlockType.UI_TAP_NODE,
            AutomationBlockType.UI_SET_TEXT,
            AutomationBlockType.UI_SET_CHECKED,
            AutomationBlockType.UI_SCROLL,
            AutomationBlockType.UI_GLOBAL_ACTION
        )
        blockedTypes.forEach { type ->
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val uiConfig = when (type) {
                AutomationBlockType.UI_TAP_NODE -> mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/button")
                AutomationBlockType.UI_SET_TEXT -> mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/input", "value" to "")
                AutomationBlockType.UI_SET_CHECKED -> mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/check", "checked" to "true")
                AutomationBlockType.UI_SCROLL -> mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/list", "direction" to "DOWN")
                AutomationBlockType.UI_GLOBAL_ACTION -> mapOf("action" to "BACK")
                else -> emptyMap()
            }
            val action = AutomationNode(type = type, config = uiConfig)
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
