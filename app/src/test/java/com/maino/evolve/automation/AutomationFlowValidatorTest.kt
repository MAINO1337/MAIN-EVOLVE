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

    @Test fun rejectsFlowWithoutTrigger() {
        val flow = AutomationFlow(name = "No trigger", nodes = listOf(AutomationNode(type = AutomationBlockType.LOG_EVENT)))
        assertTrue(validator.validate(flow).issues.any { it.code == "NO_TRIGGER" })
    }

    @Test fun rejectsUnboundedLoops() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "0"))
        val flow = AutomationFlow(
            name = "Loop",
            nodes = listOf(trigger, loop),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", loop.id))
        )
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

    @Test fun rejectsBlocksNotReachableFromATrigger() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val first = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val orphan = AutomationNode(type = AutomationBlockType.SHOW_NOTIFICATION)
        val flow = AutomationFlow(
            name = "Disconnected",
            nodes = listOf(trigger, first, orphan),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", first.id))
        )
        val issue = validator.validate(flow).issues.firstOrNull { it.code == "UNREACHABLE_BLOCK" }
        assertEquals(orphan.id, issue?.nodeId)
    }

    @Test fun rejectsOutputPortsNotProvidedByBlockType() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(
            name = "Wrong connector",
            nodes = listOf(trigger, action),
            connections = listOf(AutomationConnection(trigger.id, "YES", action.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "INVALID_PORT" })
    }

    @Test fun rejectsOutgoingConnectionFromEndBlock() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(
            name = "End has output",
            nodes = listOf(trigger, end, action),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", end.id),
                AutomationConnection(end.id, "NEXT", action.id)
            )
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "INVALID_PORT" })
    }

    @Test fun rejectsMissingRequiredWifiName() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val check = AutomationNode(type = AutomationBlockType.CHECK_WIFI_SSID)
        val flow = AutomationFlow(
            name = "Missing SSID",
            nodes = listOf(trigger, check),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", check.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "SSID_REQUIRED" })
    }

    @Test fun rejectsInvalidHttpUrl() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val request = AutomationNode(type = AutomationBlockType.HTTP_REQUEST, config = mapOf("url" to "javascript:alert(1)"))
        val flow = AutomationFlow(
            name = "Invalid request",
            nodes = listOf(trigger, request),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", request.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "HTTP_URL_INVALID" })
    }

    @Test fun acceptsAbsoluteHttpAndHttpsUrls() {
        listOf("https://example.com/api", "http://192.0.2.10/status").forEach { url ->
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val request = AutomationNode(type = AutomationBlockType.HTTP_REQUEST, config = mapOf("url" to url))
            val flow = AutomationFlow(
                name = "Valid request",
                nodes = listOf(trigger, request),
                connections = listOf(AutomationConnection(trigger.id, "NEXT", request.id))
            )
            assertFalse(validator.validate(flow).issues.any { it.code == "HTTP_URL_INVALID" })
        }
    }

    @Test fun rejectsInvalidWaitDuration() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val wait = AutomationNode(type = AutomationBlockType.WAIT, config = mapOf("durationMs" to "0"))
        val flow = AutomationFlow(
            name = "Invalid wait",
            nodes = listOf(trigger, wait),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", wait.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "WAIT_DURATION_INVALID" })
    }

    @Test fun rejectsInvalidBatteryThreshold() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val check = AutomationNode(type = AutomationBlockType.CHECK_BATTERY, config = mapOf("thresholdPercent" to "101"))
        val flow = AutomationFlow(
            name = "Invalid battery threshold",
            nodes = listOf(trigger, check),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", check.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "BATTERY_THRESHOLD_INVALID" })
    }

    @Test fun rejectsDuplicateEdges() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val edge = AutomationConnection(trigger.id, "NEXT", action.id)
        val flow = AutomationFlow(name = "Duplicate", nodes = listOf(trigger, action), connections = listOf(edge, edge))
        assertTrue(validator.validate(flow).issues.any { it.code == "DUPLICATE_EDGE" })
    }
}
