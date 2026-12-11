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

    @Test fun rejectsDuplicateEdges() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val edge = AutomationConnection(trigger.id, "NEXT", action.id)
        val flow = AutomationFlow(name = "Duplicate", nodes = listOf(trigger, action), connections = listOf(edge, edge))
        assertTrue(validator.validate(flow).issues.any { it.code == "DUPLICATE_EDGE" })
    }
    @Test fun rejectsMalformedAndroidPackageName() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val open = AutomationNode(type = AutomationBlockType.OPEN_APP, config = mapOf("packageName" to "not a package"))
        val flow = AutomationFlow(
            name = "Invalid package",
            nodes = listOf(trigger, open),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", open.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "APP_PACKAGE_INVALID" })
    }

    @Test fun rejectsInvalidVariableName() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val variable = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "bad-name", "value" to "1")
        )
        val flow = AutomationFlow(
            name = "Invalid variable",
            nodes = listOf(trigger, variable),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", variable.id))
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "VARIABLE_NAME_INVALID" })
    }

    @Test fun requiresTimeForTimeTriggerAndCondition() {
        val trigger = AutomationNode(type = AutomationBlockType.TIME_OF_DAY)
        val condition = AutomationNode(type = AutomationBlockType.CHECK_TIME_RANGE)
        val flow = AutomationFlow(
            name = "Missing time",
            nodes = listOf(trigger, condition),
            connections = listOf(AutomationConnection(trigger.id, "NEXT", condition.id))
        )
        assertEquals(2, validator.validate(flow).issues.count { it.code == "TIME_VALUE_REQUIRED" })
    }

    @Test fun requiresExpressionsForBranchBlocks() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Missing expression",
            nodes = listOf(trigger, branch, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", branch.id),
                AutomationConnection(branch.id, "YES", end.id),
                AutomationConnection(branch.id, "NO", end.id)
            )
        )
        assertTrue(validator.validate(flow).issues.any { it.code == "CONDITION_EXPRESSION_REQUIRED" })
    }

    @Test fun rejectsLoopWithoutBothRepeatAndExitPaths() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(id = "loop", type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "5"))
        val body = AutomationNode(id = "body", type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow(
            name = "Loop without exit",
            nodes = listOf(trigger, loop, body),
            connections = listOf(
                AutomationConnection("t", "NEXT", "loop"),
                AutomationConnection("loop", "NEXT", "body"),
                AutomationConnection("body", "NEXT", "loop")
            )
        )
        val issue = validator.validate(flow).issues.firstOrNull { it.code == "LOOP_OUTPUT_MISSING" }
        assertEquals("loop", issue?.nodeId)
    }

    @Test fun acceptsLoopWithExplicitBoundedExitPath() {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(id = "loop", type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "5"))
        val body = AutomationNode(id = "body", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Loop with exit",
            nodes = listOf(trigger, loop, body, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "loop"),
                AutomationConnection("loop", "NEXT", "body"),
                AutomationConnection("body", "NEXT", "loop"),
                AutomationConnection("loop", "ERROR", "end")
            )
        )
        assertTrue(validator.validate(flow).valid)
    }

}
