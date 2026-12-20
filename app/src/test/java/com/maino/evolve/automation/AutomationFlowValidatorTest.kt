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

    @Test fun rejectsEntryTriggerWithoutNextConnection() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val result = validator.validate(AutomationFlow(name = "Disconnected entry", nodes = listOf(trigger)))
        assertTrue(result.issues.any { it.code == "TRIGGER_OUTPUT_MISSING" })
    }

    @Test fun rejectsOpaqueImportedBlocksEvenWhenConnected() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val opaque = AutomationNode(type = AutomationBlockType.OPAQUE_IMPORTED, title = "Unknown Automate block")
        val flow = AutomationFlow(
            name = "Opaque import",
            nodes = listOf(trigger, opaque),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", opaque.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "OPAQUE_BLOCK_UNEXECUTABLE" })
    }
}
