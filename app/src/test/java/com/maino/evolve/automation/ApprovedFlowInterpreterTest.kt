package com.maino.evolve.automation

import kotlinx.coroutines.runBlocking
import com.maino.evolve.engine.WorkflowApprovalEngine
import org.junit.Assert.*
import org.junit.Test

class ApprovedFlowInterpreterTest {
    private fun linear(vararg nodes: AutomationNode): AutomationFlow =
        AutomationFlow(
            id = "runtime-flow",
            name = "Runtime test",
            nodes = nodes.toList(),
            connections = nodes.toList().zipWithNext().map { (a, b) -> AutomationConnection(a.id, "NEXT", b.id) }
        )

    @Test fun executesOnlyLocalVariableAndLogOperations() = runBlocking {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER,
            config = mapOf("eventType" to "NETWORK_AVAILABLE"))
        val set = AutomationNode(id = "s", type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "seen", "value" to "true"))
        val log = AutomationNode(id = "l", type = AutomationBlockType.LOG_EVENT,
            config = mapOf("message" to "observed"))
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val messages = mutableListOf<String>()
        val result = ApprovedFlowInterpreter(onLocalLog = { messages += it })
            .execute(linear(trigger, set, log, end), "t", WorkflowApprovalEngine().approve(linear(trigger, set, log, end), true).getOrThrow())
        assertTrue(result.completed)
        assertEquals("true", result.variables["seen"])
        assertEquals(listOf("observed"), messages)
    }

    @Test fun blocksExternalActions() = runBlocking {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(id = "a", type = AutomationBlockType.SHOW_NOTIFICATION,
            config = mapOf("message" to "hello"))
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val flow = linear(trigger, action, end)
        val receipt = WorkflowApprovalEngine().approve(flow, true).getOrThrow()
        val result = ApprovedFlowInterpreter().execute(flow, "t", receipt)
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("not supported"))
    }

    @Test fun failsClosedWhenConditionDataIsMissing() = runBlocking {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val check = AutomationNode(id = "c", type = AutomationBlockType.CHECK_NETWORK)
        val yes = AutomationNode(id = "y", type = AutomationBlockType.LOG_EVENT)
        val no = AutomationNode(id = "n", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Network branch",
            nodes = listOf(trigger, check, yes, no, end),
            connections = listOf(
                AutomationConnection("t", "NEXT", "c"),
                AutomationConnection("c", "YES", "y"),
                AutomationConnection("c", "NO", "n"),
                AutomationConnection("y", "NEXT", "e"),
                AutomationConnection("n", "NEXT", "e")
            )
        )
        val receipt = WorkflowApprovalEngine().approve(flow, true).getOrThrow()
        val result = ApprovedFlowInterpreter().execute(flow, "t", receipt)
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("unavailable"))
    }

    @Test fun evaluatesBooleanBranchWithDeclaredVariables() = runBlocking {
        val trigger = AutomationNode(id = "t", type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(id = "b", type = AutomationBlockType.BRANCH,
            config = mapOf("expression" to "enabled == true"))
        val yes = AutomationNode(id = "y", type = AutomationBlockType.LOG_EVENT,
            config = mapOf("message" to "yes"))
        val no = AutomationNode(id = "n", type = AutomationBlockType.LOG_EVENT,
            config = mapOf("message" to "no"))
        val end = AutomationNode(id = "e", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = "Boolean branch",
            nodes = listOf(trigger, branch, yes, no, end),
            variables = mapOf("enabled" to "true"),
            connections = listOf(
                AutomationConnection("t", "NEXT", "b"),
                AutomationConnection("b", "YES", "y"),
                AutomationConnection("b", "NO", "n"),
                AutomationConnection("y", "NEXT", "e"),
                AutomationConnection("n", "NEXT", "e")
            )
        )
        val logged = mutableListOf<String>()
        val receipt = WorkflowApprovalEngine().approve(flow, true).getOrThrow()
        val result = ApprovedFlowInterpreter(onLocalLog = { logged += it }).execute(flow, "t", receipt)
        assertTrue(result.completed)
        assertEquals(listOf("yes"), logged)
    }
}
