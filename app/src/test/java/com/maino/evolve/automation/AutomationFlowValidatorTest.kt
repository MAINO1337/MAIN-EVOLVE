package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomationFlowValidatorTest {
    private val validator = AutomationFlowValidator()

    @Test fun acceptsSimpleTriggerActionEndFlow() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_DISCONNECTED)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Wi-Fi recovery",
            nodes = listOf(trigger, action, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", action.id),
                AutomationConnection(action.id, "NEXT", end.id)
            )
        )
        assertTrue(validator.validate(flow).valid)
    }

    @Test fun rejectsBlankBlockIdentifiers() {
        val trigger = AutomationNode(id = "", type = AutomationBlockType.TRIGGER)
        val result = validator.validate(AutomationFlow(name = "bad id", nodes = listOf(trigger)))
        assertTrue(result.issues.any { it.code == "EMPTY_BLOCK_ID" })
    }

    @Test fun rejectsGraphsWithTooManyConnections() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val edges = (0..750).map { AutomationConnection(trigger.id, "NEXT", end.id) }
        val result = validator.validate(AutomationFlow(name = "large graph", nodes = listOf(trigger, end), connections = edges))
        assertTrue(result.issues.any { it.code == "TOO_MANY_CONNECTIONS" })
    }

    @Test fun rejectsFlowWithoutTrigger() {
        val flow = AutomationFlow(name = "No trigger", nodes = listOf(AutomationNode(type = AutomationBlockType.LOG_EVENT)))
        assertTrue(validator.validate(flow).issues.any { it.code == "NO_TRIGGER" })
    }

    @Test fun acceptsMultipleIndependentEntryTriggers() {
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
        val result = validator.validate(flow)
        assertTrue(result.issues.joinToString { it.code }, result.valid)
        assertFalse(result.issues.any { it.code == "MULTIPLE_TRIGGERS" })
    }

    @Test fun rejectsUnboundedLoops() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "0"))
        val flow = AutomationFlow(name = "Loop", nodes = listOf(trigger, loop))
        assertTrue(validator.validate(flow).issues.any { it.code == "UNBOUNDED_LOOP" })
    }

    @Test fun rejectsDanglingConnectionsAndInvalidPorts() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val flow = AutomationFlow(
            name = "Broken",
            nodes = listOf(trigger),
            connections = listOf(AutomationConnection(trigger.id, "ELSE", "missing"))
        )
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue("DANGLING_EDGE" in codes)
        assertTrue("INVALID_PORT" in codes)
    }
    @Test fun rejectsIncompleteConditionOutputPairs() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val check = AutomationNode(type = AutomationBlockType.CHECK_NETWORK)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Incomplete condition",
            nodes = listOf(trigger, check, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", check.id),
                AutomationConnection(check.id, "YES", end.id)
            )
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "CONDITION_OUTPUT_INCOMPLETE" })
    }

    @Test fun rejectsInvalidBatteryThresholdAndEmptyWifiCondition() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val battery = AutomationNode(type = AutomationBlockType.CHECK_BATTERY, config = mapOf("thresholdPercent" to "140"))
        val wifi = AutomationNode(type = AutomationBlockType.CHECK_WIFI_SSID, config = mapOf("ssid" to ""))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid conditions",
            nodes = listOf(trigger, battery, wifi, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", battery.id),
                AutomationConnection(battery.id, "NEXT", wifi.id),
                AutomationConnection(wifi.id, "NEXT", end.id)
            )
        )
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue("BATTERY_THRESHOLD_INVALID" in codes)
        assertTrue("WIFI_SSID_EMPTY" in codes)
    }

    @Test fun rejectsWaitWithoutSafeDuration() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val wait = AutomationNode(type = AutomationBlockType.WAIT, config = mapOf("durationMs" to "999999999"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid wait",
            nodes = listOf(trigger, wait, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", wait.id),
                AutomationConnection(wait.id, "NEXT", end.id)
            )
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "WAIT_DURATION_INVALID" })
    }

    @Test fun rejectsActionWithoutOutgoingConnection() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(name = "Truncated flow", nodes = listOf(trigger, action),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", action.id)))
        assertTrue(validator.validate(flow).issues.any { it.code == "OUTPUT_MISSING" })
    }

    @Test fun rejectsReservedAndInvalidFlowVariableNames() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid variables",
            nodes = listOf(trigger, end),
            variables = mapOf("battery" to "99", "" to "empty"),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue("RESERVED_VARIABLE_NAME" in codes)
        assertTrue("FLOW_VARIABLE_NAME_INVALID" in codes)
    }

    @Test fun rejectsSetVariableBlocksThatShadowDeviceState() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "charging", "value" to "true"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Reserved variable",
            nodes = listOf(trigger, set, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", set.id),
                AutomationConnection(set.id, "NEXT", end.id)
            )
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "RESERVED_VARIABLE_NAME" })
    }

    @Test fun rejectsVariableNamesThatCannotBeReferencedByExpressions() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Invalid identifier",
            nodes = listOf(trigger, end),
            variables = mapOf("not a variable" to "value"),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "FLOW_VARIABLE_NAME_INVALID" })
        assertTrue(SafeConditionExpression.isValidVariableName("user.profile_1"))
        assertFalse(SafeConditionExpression.isValidVariableName("user profile"))
    }

    @Test fun enforcesFlowVariableCountLimit() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val variables = (1..251).associate { "variable$it" to it.toString() }
        val flow = AutomationFlow(
            name = "Too many variables",
            nodes = listOf(trigger, end),
            variables = variables,
            connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "TOO_MANY_VARIABLES" })
    }

}
