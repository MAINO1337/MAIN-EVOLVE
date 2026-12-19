package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowFiberGraphRuntimeAdvancedTest {
    @Test
    fun siblingForksReceiveIndependentVariableSnapshots() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val firstFork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf(
            "stopWithParent" to "false"
        ))
        val changeParent = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf(
            "name" to "marker", "value" to "\"parent-updated\""
        ))
        val secondFork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf(
            "stopWithParent" to "false"
        ))
        val firstAction = AutomationNode(type = AutomationBlockType.ACTION)
        val secondAction = AutomationNode(type = AutomationBlockType.ACTION)
        val firstEnd = AutomationNode(type = AutomationBlockType.END)
        val secondEnd = AutomationNode(type = AutomationBlockType.END)
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "sibling-fork-isolation",
            "Sibling fork isolation",
            listOf(trigger, firstFork, changeParent, secondFork, firstAction, secondAction, firstEnd, secondEnd, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = firstFork.id),
                AutomationConnection(firstFork.id, "NEW", firstAction.id),
                AutomationConnection(firstAction.id, toNodeId = firstEnd.id),
                AutomationConnection(firstFork.id, "OK", changeParent.id),
                AutomationConnection(changeParent.id, toNodeId = secondFork.id),
                AutomationConnection(secondFork.id, "NEW", secondAction.id),
                AutomationConnection(secondAction.id, toNodeId = secondEnd.id),
                AutomationConnection(secondFork.id, "OK", parentEnd.id)
            ),
            variables = mapOf("marker" to "\"initial\"")
        )
        val observed = linkedMapOf<String, String>()
        val dispatcher = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                observed[node.id] = variables["marker"].orEmpty()
                return WorkflowActionOutcome(true, "captured marker")
            }
        }

        val result = AutomationFlowRuntime(dispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("\"initial\"", observed[firstAction.id])
        assertEquals("\"parent-updated\"", observed[secondAction.id])
        assertEquals("\"parent-updated\"", result.variables["marker"])
    }

    @Test
    fun nestedDetachedForkCompletesWithoutMutatingParentOrGrandparent() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val outerFork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf(
            "stopWithParent" to "false"
        ))
        val innerFork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf(
            "stopWithParent" to "false"
        ))
        val childWrite = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf(
            "name" to "branchValue", "value" to "\"grandchild\""
        ))
        val childAction = AutomationNode(type = AutomationBlockType.ACTION)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val outerEnd = AutomationNode(type = AutomationBlockType.END)
        val parentWrite = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf(
            "name" to "branchValue", "value" to "\"parent\""
        ))
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "nested-detached-fork",
            "Nested detached fork",
            listOf(trigger, outerFork, innerFork, childWrite, childAction, childEnd, outerEnd, parentWrite, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = outerFork.id),
                AutomationConnection(outerFork.id, "NEW", innerFork.id),
                AutomationConnection(innerFork.id, "NEW", childWrite.id),
                AutomationConnection(childWrite.id, toNodeId = childAction.id),
                AutomationConnection(childAction.id, toNodeId = childEnd.id),
                AutomationConnection(innerFork.id, "OK", outerEnd.id),
                AutomationConnection(outerFork.id, "OK", parentWrite.id),
                AutomationConnection(parentWrite.id, toNodeId = parentEnd.id)
            ),
            variables = mapOf("branchValue" to "\"root\"")
        )
        var grandchildValue: String? = null
        val dispatcher = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                grandchildValue = variables["branchValue"]
                return WorkflowActionOutcome(true, "captured grandchild environment")
            }
        }

        val result = AutomationFlowRuntime(dispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("\"grandchild\"", grandchildValue)
        assertEquals("\"parent\"", result.variables["branchValue"])
        assertTrue(result.trace.count { it.contains("FORK STARTED") } >= 2)
    }
}
