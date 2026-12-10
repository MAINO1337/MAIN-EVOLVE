package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.*
import org.junit.Test

class WorkflowApprovalEngineTest {
    private fun safeFlow() : AutomationFlow {
        val trigger = AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        return AutomationFlow(
            id = "flow-1",
            name = "Record network event",
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection("trigger", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
    }

    @Test fun validLocalWorkflowCanReceiveScopedApproval() {
        val flow = safeFlow()
        val engine = WorkflowApprovalEngine()
        val result = engine.approve(flow, userConfirmed = true, approvedAt = 1234L)
        assertTrue(result.isSuccess)
        val receipt = result.getOrThrow()
        assertEquals("flow-1", receipt.flowId)
        assertEquals(1234L, receipt.approvedAt)
        assertTrue(engine.isCurrent(flow, receipt))
    }

    @Test fun explicitConfirmationIsRequired() {
        val result = WorkflowApprovalEngine().approve(safeFlow(), userConfirmed = false)
        assertTrue(result.isFailure)
    }

    @Test fun unsupportedPrivilegedBlocksCannotBeApproved() {
        val trigger = AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER)
        val shell = AutomationNode(
            id = "shell",
            type = AutomationBlockType.SHELL_COMMAND,
            config = mapOf("command" to "id")
        )
        val flow = AutomationFlow(
            id = "unsafe",
            name = "Privileged flow",
            nodes = listOf(trigger, shell),
            connections = listOf(AutomationConnection("trigger", "NEXT", "shell"))
        )
        val assessment = WorkflowApprovalEngine().assess(flow)
        assertFalse(assessment.approvable)
        assertTrue(assessment.blockedReasons.any { it.contains("SHELL_COMMAND") })
        assertTrue(WorkflowApprovalEngine().approve(flow, true).isFailure)
    }

    @Test fun changingApprovedActionInvalidatesReceipt() {
        val engine = WorkflowApprovalEngine()
        val original = safeFlow()
        val receipt = engine.approve(original, true).getOrThrow()
        val changed = original.copy(
            nodes = original.nodes.map { node ->
                if (node.id == "log") node.copy(config = mapOf("message" to "different")) else node
            }
        )
        assertFalse(engine.isCurrent(changed, receipt))
    }

    @Test fun notificationCapabilityIsIncludedInApprovalScope() {
        val trigger = AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER)
        val notify = AutomationNode(
            id = "notify",
            type = AutomationBlockType.SHOW_NOTIFICATION,
            config = mapOf("message" to "Done")
        )
        val flow = AutomationFlow(
            id = "notify-flow",
            name = "Notify",
            nodes = listOf(trigger, notify),
            connections = listOf(AutomationConnection("trigger", "NEXT", "notify"))
        )
        val assessment = WorkflowApprovalEngine().assess(flow)
        assertTrue(assessment.approvable)
        assertEquals(setOf("POST_NOTIFICATIONS"), assessment.requiredCapabilities)
    }
}
