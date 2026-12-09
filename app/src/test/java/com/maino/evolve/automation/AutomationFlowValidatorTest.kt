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
