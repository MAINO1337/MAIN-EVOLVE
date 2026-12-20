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

    @Test fun validatesNetworkTriggerCapabilityFilters() {
        fun issues(config: Map<String, String>) = validator.validate(AutomationFlow(
            name = "Network transition",
            nodes = listOf(AutomationNode(type = AutomationBlockType.NETWORK_VALIDATED, config = config))
        )).issues.map { it.code }

        assertTrue(validator.validate(AutomationFlow(
            name = "Validated Wi-Fi",
            nodes = listOf(AutomationNode(
                type = AutomationBlockType.NETWORK_VALIDATED,
                config = mapOf("wifi" to "true", "validated" to "true", "metered" to "false")
            ))
        )).valid)
        assertTrue("NETWORK_TRIGGER_FILTER_INVALID" in issues(mapOf("wifi" to "yes")))
        assertTrue("NETWORK_TRIGGER_FILTER_INVALID" in issues(mapOf("validated" to "any")))
        assertTrue(issues(emptyMap()).isEmpty())
    }

    @Test fun acceptsValidLocalTimeTriggerSchedules() {
        val flow = AutomationFlow(
            name = "Weekday schedule",
            nodes = listOf(AutomationNode(
                type = AutomationBlockType.TIME_OF_DAY,
                config = mapOf("time" to "7:30", "repeat" to "WEEKDAYS")
            ))
        )
        assertTrue(validator.validate(flow).issues.toString(), validator.validate(flow).valid)
    }

    @Test fun draftPreviewAllowsUnstampedOnceButApprovalValidationRequiresItsStamp() {
        val flow = AutomationFlow(
            name = "One-time schedule",
            nodes = listOf(AutomationNode(
                type = AutomationBlockType.TIME_OF_DAY,
                config = mapOf("time" to "08:00", "repeat" to "ONCE")
            ))
        )
        assertTrue(validator.validate(flow, requireOnceStamp = false).valid)
        assertTrue("TIME_TRIGGER_ONCE_TIMESTAMP_MISSING" in validator.validate(flow).issues.map { it.code })
    }

    @Test fun rejectsInvalidTimeRepeatCustomDaysAndUnstampedOnceTriggers() {
        fun codes(config: Map<String, String>) = validator.validate(AutomationFlow(
            name = "Invalid time",
            nodes = listOf(AutomationNode(type = AutomationBlockType.TIME_OF_DAY, config = config))
        )).issues.map { it.code }
        assertTrue("TIME_TRIGGER_TIME_INVALID" in codes(mapOf("time" to "25:80", "repeat" to "DAILY")))
        assertTrue("TIME_TRIGGER_REPEAT_INVALID" in codes(mapOf("time" to "08:00", "repeat" to "FORTNIGHTLY")))
        assertTrue("TIME_TRIGGER_CUSTOM_DAYS_INVALID" in codes(mapOf("time" to "08:00", "repeat" to "CUSTOM", "days" to "MON,MON")))
        assertTrue("TIME_TRIGGER_ONCE_TIMESTAMP_MISSING" in codes(mapOf("time" to "08:00", "repeat" to "ONCE")))
    }

    @Test fun validatesUIActionSelectorsAndRejectsMissingTargetsOrArguments() {
        val trigger = AutomationNode(id = "trigger-ui", type = AutomationBlockType.TRIGGER)
        val tap = AutomationNode(
            id = "tap-ui",
            type = AutomationBlockType.UI_TAP_NODE,
            config = mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/continue")
        )
        val end = AutomationNode(id = "end-ui", type = AutomationBlockType.END)
        val valid = AutomationFlow(
            name = "UI tap",
            nodes = listOf(trigger, tap, end),
            connections = listOf(AutomationConnection("trigger-ui", "NEXT", "tap-ui"), AutomationConnection("tap-ui", "NEXT", "end-ui"))
        )
        assertTrue(validator.validate(valid).valid)

        val dynamicPackage = valid.copy(nodes = listOf(trigger, tap.copy(config = mapOf("packageName" to "=targetPackage", "resourceId" to "com.example.app:id/continue")), end))
        assertTrue("workflow variable package names are allowed for runtime resolution", validator.validate(dynamicPackage).valid)

        val invalidPackage = valid.copy(nodes = listOf(trigger, tap.copy(config = mapOf("packageName" to "bad package", "resourceId" to "com.example.app:id/continue")), end))
        assertTrue("UI_ACTION_PACKAGE_INVALID" in validator.validate(invalidPackage).issues.map { it.code })

        val noSelector = valid.copy(nodes = listOf(trigger, tap.copy(config = mapOf("packageName" to "com.example.app")), end))
        assertTrue("UI_ACTION_SELECTOR_MISSING" in validator.validate(noSelector).issues.map { it.code })

        val noTextValue = valid.copy(nodes = listOf(trigger, tap.copy(type = AutomationBlockType.UI_SET_TEXT), end))
        assertTrue("UI_ACTION_TEXT_VALUE_MISSING" in validator.validate(noTextValue).issues.map { it.code })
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

    @Test fun acceptsMultipleIndependentTriggerEntryPoints() {
        val wifi = AutomationNode(id = "wifi-entry", type = AutomationBlockType.WIFI_CONNECTED)
        val battery = AutomationNode(id = "battery-entry", type = AutomationBlockType.BATTERY_CHANGED)
        val wifiEnd = AutomationNode(id = "wifi-end", type = AutomationBlockType.END)
        val batteryEnd = AutomationNode(id = "battery-end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Multiple entry points",
            nodes = listOf(wifi, battery, wifiEnd, batteryEnd),
            connections = listOf(
                AutomationConnection(wifi.id, toNodeId = wifiEnd.id),
                AutomationConnection(battery.id, toNodeId = batteryEnd.id)
            )
        )
        assertTrue(validator.validate(flow).issues.toString(), validator.validate(flow).valid)
    }

    @Test fun rejectsFlowWithoutTrigger() {
        val flow = AutomationFlow(name = "No trigger", nodes = listOf(AutomationNode(type = AutomationBlockType.LOG_EVENT)))
        assertTrue(validator.validate(flow).issues.any { it.code == "NO_TRIGGER" })
    }

    @Test fun acceptsForEachWithDoLoopAndNoOkTarget() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(type = AutomationBlockType.FOR_EACH, config = mapOf("container" to "items"))
        val body = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(
            name = "For Each",
            nodes = listOf(trigger, each, body),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", each.id),
                AutomationConnection(each.id, "DO", body.id),
                AutomationConnection(body.id, "NEXT", each.id)
            )
        )
        assertTrue(validator.validate(flow).issues.toString(), validator.validate(flow).valid)
    }

    @Test fun rejectsForEachWithoutContainerOrReturningDoPath() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(type = AutomationBlockType.FOR_EACH)
        val body = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Broken For Each",
            nodes = listOf(trigger, each, body, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", each.id),
                AutomationConnection(each.id, "DO", body.id),
                AutomationConnection(body.id, "NEXT", end.id)
            )
        )
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue("EMPTY_FOR_EACH_CONTAINER" in codes)
        assertTrue("FOR_EACH_DO_NOT_RETURN" in codes)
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
}
