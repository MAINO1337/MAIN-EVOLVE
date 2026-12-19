package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberBlocksFailClosedTest {
    @Test fun subroutineIsNotDispatchedAsAnOrdinaryAndroidAction() {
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

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("graph-level fiber execution is not integrated"))
    }
}
