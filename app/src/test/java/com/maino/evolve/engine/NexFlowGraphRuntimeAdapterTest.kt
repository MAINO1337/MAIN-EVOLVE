package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class NexFlowGraphRuntimeAdapterTest {
    @Test fun executesSupportedLinearActionsThroughUpstreamInterpreter() = runBlocking {
        val dispatched = mutableListOf<AutomationNode>()
        val result = NexFlowGraphRuntimeAdapter().execute(
            flow = flow(
                listOf(
                    node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")),
                    node("open", AutomationBlockType.OPEN_APP, mapOf("packageName" to "{{g:targetPackage}}")),
                    node("wait", AutomationBlockType.WAIT, mapOf("durationMs" to "1")),
                    node("end", AutomationBlockType.END)
                )
            ),
            trigger = "MANUAL",
            dispatcher = object : ContextualWorkflowActionDispatcher {
                override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                    dispatched += node.copy(config = node.config + ("resolvedPackage" to (variables["g:targetPackage"] ?: "")))
                    return WorkflowActionOutcome(true, "ok")
                }
            },
            globalVariables = mapOf("targetPackage" to "com.example.app")
        )
        assertTrue(result.completed)
        assertEquals(listOf(AutomationBlockType.OPEN_APP, AutomationBlockType.WAIT), dispatched.map { it.type })
        assertEquals("com.example.app", dispatched.first().config["resolvedPackage"])
        assertTrue(result.trace.any { it.contains("SUCCESS") })
    }

    @Test fun selectsOnlySupportedLinearGraphsForTheUpstreamInterpreter() {
        val linear = flow(listOf(
            node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")),
            node("open", AutomationBlockType.OPEN_APP, mapOf("packageName" to "com.example.app")),
            node("end", AutomationBlockType.END)
        ))
        assertTrue(NexFlowGraphRuntimeAdapter().supports(linear))
        val branched = linear.copy(connections = linear.connections + AutomationConnection("open", "YES", "end"))
        assertFalse(NexFlowGraphRuntimeAdapter().supports(branched))
    }

    @Test fun keepsAutomateExpressionGraphsOnTheNativeInterpreterPath() {
        val expressionFlow = flow(listOf(
            node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")),
            node("set", AutomationBlockType.SET_VARIABLE, mapOf("name" to "result", "value" to "=1 + 2")),
            node("end", AutomationBlockType.END)
        ))
        assertFalse(NexFlowGraphRuntimeAdapter().supports(expressionFlow))
    }

    @Test fun evaluatesSupportedConditionsBeforeDispatchingAnyAction() = runBlocking {
        val graph = flow(listOf(
            node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")),
            node("battery", AutomationBlockType.CHECK_BATTERY, mapOf("thresholdPercent" to "25")),
            node("open", AutomationBlockType.OPEN_APP, mapOf("packageName" to "com.example.app")),
            node("end", AutomationBlockType.END)
        ))
        var dispatched = 0
        val result = NexFlowGraphRuntimeAdapter().execute(
            graph,
            "MANUAL",
            WorkflowActionDispatcher { dispatched++; WorkflowActionOutcome(true, "ok") },
            conditionEvaluator = WorkflowConditionEvaluator { _, _ -> false }
        )
        assertFalse(result.completed)
        assertEquals(0, dispatched)
        assertTrue(result.blockedReason.orEmpty().contains("BATTERY_LEVEL"))
    }

    @Test fun rejectsBranchingGraphsInsteadOfFlatteningThem() = runBlocking {
        val nodes = listOf(
            node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")),
            node("open", AutomationBlockType.OPEN_APP, mapOf("packageName" to "com.example.app")),
            node("wait", AutomationBlockType.WAIT, mapOf("durationMs" to "1")),
            node("end", AutomationBlockType.END)
        )
        val graph = flow(nodes).copy(connections = listOf(
            AutomationConnection("trigger", "NEXT", "open"),
            AutomationConnection("open", "NEXT", "wait"),
            AutomationConnection("open", "YES", "end"),
            AutomationConnection("wait", "NEXT", "end")
        ))
        var dispatchCount = 0
        val result = NexFlowGraphRuntimeAdapter().execute(
            graph, "MANUAL",
            WorkflowActionDispatcher { dispatchCount++; WorkflowActionOutcome(true, "ok") }
        )
        assertFalse(result.completed)
        assertEquals(0, dispatchCount)
        assertTrue(result.blockedReason.orEmpty().isNotBlank())
    }

    @Test fun rejectsTriggerMismatchBeforeAnyAction() = runBlocking {
        var dispatchCount = 0
        val result = NexFlowGraphRuntimeAdapter().execute(
            flow(listOf(
                node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "WIFI_CONNECTED")),
                node("open", AutomationBlockType.OPEN_APP, mapOf("packageName" to "com.example.app")),
                node("end", AutomationBlockType.END)
            )),
            "POWER_CONNECTED",
            WorkflowActionDispatcher { dispatchCount++; WorkflowActionOutcome(true, "ok") }
        )
        assertFalse(result.completed)
        assertEquals(0, dispatchCount)
    }

    @Test fun sharedNexFlowRateLimiterCapsCallsAcrossAdapterInstances() = runBlocking {
        val flowId = "rate-limit-test-${System.nanoTime()}"
        val nodes = buildList {
            add(node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")))
            repeat(6) { index ->
                add(node("call-$index", AutomationBlockType.DIAL_NUMBER, mapOf("phoneNumber" to "+27123456789")))
            }
            add(node("end", AutomationBlockType.END))
        }
        val graph = flow(nodes).copy(id = flowId)
        var dispatchedCalls = 0
        val dispatcher = WorkflowActionDispatcher {
            dispatchedCalls++
            WorkflowActionOutcome(true, "call accepted by test dispatcher")
        }

        val first = NexFlowGraphRuntimeAdapter().execute(graph, "MANUAL", dispatcher)
        assertTrue(first.completed)
        assertEquals(5, dispatchedCalls)
        assertTrue(first.trace.any { it.contains("rate_limited:5") })

        val second = NexFlowGraphRuntimeAdapter().execute(graph, "MANUAL", dispatcher)
        assertTrue(second.completed)
        assertEquals("A new adapter instance must not reset the per-flow call budget.", 5, dispatchedCalls)
        assertTrue(second.trace.any { it.contains("rate_limited:5") })
    }

    @Test fun upstreamCallBudgetUsesSlidingWindowAndIsSharedAcrossRuns() = runBlocking {
        val flowId = "rate-limit-test-${System.nanoTime()}"
        val nodes = buildList {
            add(node("trigger", AutomationBlockType.TRIGGER, mapOf("event" to "MANUAL")))
            repeat(6) { index ->
                add(node("call-$index", AutomationBlockType.DIAL_NUMBER, mapOf("phoneNumber" to "+27123456789")))
            }
            add(node("end", AutomationBlockType.END))
        }
        val graph = flow(nodes).copy(id = flowId)
        var dispatchedCalls = 0
        val dispatcher = WorkflowActionDispatcher {
            dispatchedCalls++
            WorkflowActionOutcome(true, "test dispatcher accepted call")
        }

        val first = NexFlowGraphRuntimeAdapter().execute(graph, "MANUAL", dispatcher)
        assertTrue(first.completed)
        assertEquals(5, dispatchedCalls)
        assertTrue(first.trace.any { it.contains("rate_limited:5") })

        val second = NexFlowGraphRuntimeAdapter().execute(graph, "MANUAL", dispatcher)
        assertTrue(second.completed)
        assertEquals("A new adapter instance must not reset the flow's call budget.", 5, dispatchedCalls)
        assertTrue(second.trace.any { it.contains("rate_limited:5") })
    }

    private fun flow(nodes: List<AutomationNode>) = AutomationFlow(
        name = "NexFlow adapter test",
        nodes = nodes,
        connections = nodes.zipWithNext().map { (from, to) -> AutomationConnection(from.id, "NEXT", to.id) }
    )

    private fun node(id: String, type: AutomationBlockType, config: Map<String, String> = emptyMap()) =
        AutomationNode(id = id, type = type, config = config)
}
