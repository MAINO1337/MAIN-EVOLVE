package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberBlockValidationTest {
    @Test fun subroutineRequiresNewAndOkPaths() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val subroutine = AutomationNode(type = AutomationBlockType.SUBROUTINE)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val callerEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "subroutine-ports", "Subroutine ports",
            listOf(trigger, subroutine, childEnd, callerEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = subroutine.id),
                AutomationConnection(subroutine.id, "NEW", childEnd.id),
                AutomationConnection(subroutine.id, "OK", callerEnd.id)
            )
        )

        val result = AutomationFlowValidator().validate(flow)

        assertTrue(result.issues.toString(), result.valid)
    }

    @Test fun forkRequiresNewAndOkPaths() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fork-ports", "Fork ports",
            listOf(trigger, fork, childEnd, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "NEW", childEnd.id),
                AutomationConnection(fork.id, "OK", parentEnd.id)
            )
        )

        val result = AutomationFlowValidator().validate(flow)

        assertTrue(result.issues.toString(), result.valid)
    }

    @Test fun missingFiberPathIsRejected() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK)
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fork-missing-new", "Fork missing NEW path",
            listOf(trigger, fork, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "OK", parentEnd.id)
            )
        )

        val result = AutomationFlowValidator().validate(flow)

        assertFalse(result.valid)
        assertTrue(result.issues.any { it.code == "FIBER_OUTPUT_MISSING" && it.nodeId == fork.id })
    }

    @Test fun fiberStopIsAnActionAndDoesNotRequireExtraOutputPorts() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val stop = AutomationNode(type = AutomationBlockType.FIBER_STOP)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-stop", "Fiber stop",
            listOf(trigger, stop, end),
            listOf(
                AutomationConnection(trigger.id, toNodeId = stop.id),
                AutomationConnection(stop.id, toNodeId = end.id)
            )
        )

        val result = AutomationFlowValidator().validate(flow)

        assertTrue(result.issues.toString(), result.valid)
    }
}
