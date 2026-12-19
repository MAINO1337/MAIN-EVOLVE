package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberGraphRuntimeTest {
    private val successDispatcher = WorkflowActionDispatcher { WorkflowActionOutcome(true, "ok") }

    @Test fun subroutineSuspendsCallerAndReturnsOnlyNamedVariables() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val call = AutomationNode(type = AutomationBlockType.SUBROUTINE, config = mapOf("returnVariables" to "result"))
        val childSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "result", "value" to "\"after\""))
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val callerSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "callerContinued", "value" to "\"continued\""))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-subroutine", "Subroutine integration",
            listOf(trigger, call, childSet, childEnd, callerSet, end),
            listOf(
                AutomationConnection(trigger.id, toNodeId = call.id),
                AutomationConnection(call.id, "NEW", childSet.id),
                AutomationConnection(childSet.id, toNodeId = childEnd.id),
                AutomationConnection(call.id, "OK", callerSet.id),
                AutomationConnection(callerSet.id, toNodeId = end.id)
            ),
            variables = mapOf("result" to "\"before\"", "private" to "\"parent\"")
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("after", result.variables["result"])
        assertEquals("continued", result.variables["callerContinued"])
        assertEquals("\"parent\"", result.variables["private"])
        assertTrue(result.trace.any { it.contains("SUBROUTINE STARTED") })
    }

    @Test fun detachedForkRunsIndependentlyAndDoesNotMergeChildVariables() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf("stopWithParent" to "false"))
        val childSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "childOnly", "value" to "1"))
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val parentSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "parentOnly", "value" to "2"))
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-fork", "Fork integration",
            listOf(trigger, fork, childSet, childEnd, parentSet, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "NEW", childSet.id),
                AutomationConnection(childSet.id, toNodeId = childEnd.id),
                AutomationConnection(fork.id, "OK", parentSet.id),
                AutomationConnection(parentSet.id, toNodeId = parentEnd.id)
            )
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("2", result.variables["parentOnly"])
        assertFalse(result.variables.containsKey("childOnly"))
        assertTrue(result.trace.any { it.contains("FORK STARTED") })
        assertTrue(result.trace.any { it.contains("ALL FIBERS COMPLETE") })
    }

    @Test fun fiberStopCancelsTargetedChildWithoutStoppingRequester() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf("childFiberUriVariable" to "childUri"))
        val childSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "childRan", "value" to "true"))
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val stop = AutomationNode(type = AutomationBlockType.FIBER_STOP, config = mapOf("fiberUri" to "childUri"))
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-stop", "Fiber stop integration",
            listOf(trigger, fork, childSet, childEnd, stop, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "NEW", childSet.id),
                AutomationConnection(childSet.id, toNodeId = childEnd.id),
                AutomationConnection(fork.id, "OK", stop.id),
                AutomationConnection(stop.id, toNodeId = parentEnd.id)
            )
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertTrue(result.trace.any { it.contains("FIBER STOPPED") })
        assertFalse(result.variables.containsKey("childRan"))
    }

    @Test fun subroutineFailureFailsWaitingCallerAndIsReported() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val call = AutomationNode(type = AutomationBlockType.SUBROUTINE)
        val childAction = AutomationNode(type = AutomationBlockType.ACTION)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val callerEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-failure", "Fiber failure",
            listOf(trigger, call, childAction, childEnd, callerEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = call.id),
                AutomationConnection(call.id, "NEW", childAction.id),
                AutomationConnection(childAction.id, toNodeId = childEnd.id),
                AutomationConnection(call.id, "OK", callerEnd.id)
            )
        )
        val failingDispatcher = WorkflowActionDispatcher { WorkflowActionOutcome(false, "deliberate child failure") }

        val result = AutomationFlowRuntime(failingDispatcher).execute(flow, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("deliberate child failure"))
    }

    @Test fun nestedSubroutinesReturnValuesThroughEachSuspendedCaller() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val outer = AutomationNode(type = AutomationBlockType.SUBROUTINE, config = mapOf("returnVariables" to "answer"))
        val inner = AutomationNode(type = AutomationBlockType.SUBROUTINE, config = mapOf("returnVariables" to "answer"))
        val set = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "answer", "value" to "\"nested\""))
        val innerEnd = AutomationNode(type = AutomationBlockType.END)
        val outerEnd = AutomationNode(type = AutomationBlockType.END)
        val rootEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "nested-fibers", "Nested subroutines",
            listOf(trigger, outer, inner, set, innerEnd, outerEnd, rootEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = outer.id),
                AutomationConnection(outer.id, "NEW", inner.id),
                AutomationConnection(outer.id, "OK", rootEnd.id),
                AutomationConnection(inner.id, "NEW", set.id),
                AutomationConnection(inner.id, "OK", outerEnd.id),
                AutomationConnection(set.id, toNodeId = innerEnd.id)
            ),
            variables = mapOf("answer" to "\"initial\"")
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("nested", result.variables["answer"])
        assertTrue(result.trace.count { it.contains("SUBROUTINE STARTED") } == 2)
    }

    @Test fun fiberStopWithUnknownTargetFailsClosed() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val stop = AutomationNode(type = AutomationBlockType.FIBER_STOP, config = mapOf("fiberUri" to "\"missing-fiber\""))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-stop-unknown", "Unknown fiber target",
            listOf(trigger, stop, end),
            listOf(
                AutomationConnection(trigger.id, toNodeId = stop.id),
                AutomationConnection(stop.id, toNodeId = end.id)
            )
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("Unknown workflow fiber"))
    }


    @Test fun collectionMutationsKeepExistingSemanticsInsideSubroutine() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val call = AutomationNode(type = AutomationBlockType.SUBROUTINE, config = mapOf("returnVariables" to "items,settings"))
        val add = AutomationNode(type = AutomationBlockType.ARRAY_ADD, config = mapOf(
            "arrayName" to "items", "index" to "null", "value" to "2"
        ))
        val put = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "settings", "key" to "\"mode\"", "value" to "\"fast\""
        ))
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val callerEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-collections", "Fiber collection compatibility",
            listOf(trigger, call, add, put, childEnd, callerEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = call.id),
                AutomationConnection(call.id, "NEW", add.id),
                AutomationConnection(add.id, toNodeId = put.id),
                AutomationConnection(put.id, toNodeId = childEnd.id),
                AutomationConnection(call.id, "OK", callerEnd.id)
            ),
            variables = mapOf("items" to "[1]", "settings" to "{}")
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("[1.0,2.0]", result.variables["items"])
        assertEquals("{\"mode\":\"fast\"}", result.variables["settings"])
    }


    @Test fun fiberStopWithoutUriIsAutomateCompatibleNoOp() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val stop = AutomationNode(type = AutomationBlockType.FIBER_STOP)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fiber-stop-noop", "Fiber Stop default",
            listOf(trigger, stop, end),
            listOf(
                AutomationConnection(trigger.id, toNodeId = stop.id),
                AutomationConnection(stop.id, toNodeId = end.id)
            )
        )

        val result = AutomationFlowRuntime(successDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertTrue(result.trace.any { it.contains("no target configured; no-op") })
    }


    @Test fun forkPublishesParentFiberUriInsideChildEnvironment() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf(
            "stopWithParent" to "false",
            "parentFiberUriVariable" to "parentUri",
            "childFiberUriVariable" to "childUri"
        ))
        val childSet = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf(
            "name" to "observedParent", "value" to "parentUri"
        ))
        val childAction = AutomationNode(type = AutomationBlockType.ACTION)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "fork-parent-uri", "Fork parent URI",
            listOf(trigger, fork, childSet, childAction, childEnd, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "NEW", childSet.id),
                AutomationConnection(childSet.id, toNodeId = childAction.id),
                AutomationConnection(childAction.id, toNodeId = childEnd.id),
                AutomationConnection(fork.id, "OK", parentEnd.id)
            )
        )
        var observedParent: String? = null
        val contextualDispatcher = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                observedParent = variables.entries.firstOrNull { it.key == "observedParent" }?.value
                return WorkflowActionOutcome(true, "captured child variables")
            }
        }

        val result = AutomationFlowRuntime(contextualDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("root", observedParent)
        assertTrue(result.trace.any { it.contains("ALL FIBERS COMPLETE") })
    }

    @Test fun forkConfiguredToStopWithParentIsCancelledWhenParentCompletes() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val fork = AutomationNode(type = AutomationBlockType.FORK, config = mapOf("stopWithParent" to "true"))
        val childAction = AutomationNode(type = AutomationBlockType.ACTION)
        val childEnd = AutomationNode(type = AutomationBlockType.END)
        val parentEnd = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            "attached-fork", "Attached fork cancellation",
            listOf(trigger, fork, childAction, childEnd, parentEnd),
            listOf(
                AutomationConnection(trigger.id, toNodeId = fork.id),
                AutomationConnection(fork.id, "NEW", childAction.id),
                AutomationConnection(childAction.id, toNodeId = childEnd.id),
                AutomationConnection(fork.id, "OK", parentEnd.id)
            )
        )
        val countingDispatcher = object : WorkflowActionDispatcher {
            var calls = 0
            override fun dispatch(node: AutomationNode): WorkflowActionOutcome {
                calls++
                return WorkflowActionOutcome(true, "unexpected child action")
            }
        }

        val result = AutomationFlowRuntime(countingDispatcher).execute(flow, "MANUAL")

        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals(0, countingDispatcher.calls)
    }

}
