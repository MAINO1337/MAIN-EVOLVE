package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberControlDispatchTest {
    @Test fun subroutineRunsGraphPathsWithoutCallingAndroidActionDispatcher() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val subroutine = AutomationNode(type = AutomationBlockType.SUBROUTINE)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val callerEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "subroutine-safe-gate", "Subroutine safe gate",
            listOf(trigger, subroutine, childEnd, callerEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = subroutine.id),
                AutomationConnection(subroutine.id, "NEW", childEnd.id),
                AutomationConnection(subroutine.id, "OK", callerEnd.id)
            )
        )
        val runtime = AutomationFlowRuntime(
            WorkflowActionDispatcher { throw AssertionError("Fiber control must not reach Android action dispatch.") }
        )

        val result = runtime.execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertTrue(result.trace.any { it.contains("SUBROUTINE STARTED") })
        assertTrue(result.trace.any { it.contains("ALL FIBERS COMPLETE") })
    }
}
