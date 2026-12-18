package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationNode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class WorkflowExecutionAdmissionTest {
    @Test fun liveExecutionDisabledAlwaysBlocksEvenIfApprovalWasPreviouslyGranted() {
        assertEquals(
            "Live workflow execution is disabled until the approval and release gates are complete.",
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = false,
                explicitlyApproved = true
            )
        )
    }

    @Test fun enabledExecutionStillRequiresExplicitApproval() {
        assertEquals(
            "Workflow has not received explicit user approval.",
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = true,
                explicitlyApproved = false
            )
        )
    }

    @Test fun executionIsAdmittedOnlyWhenBothGatesAreSatisfied() {
        assertNull(
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = true,
                explicitlyApproved = true
            )
        )
    }
    @Test fun actionDispatcherRechecksApprovalBeforeEveryDeviceAction() {
        var approvalCurrent = true
        val dispatched = mutableListOf<String>()
        val delegate = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(
                node: AutomationNode,
                variables: Map<String, String>
            ): WorkflowActionOutcome {
                dispatched += node.id
                return WorkflowActionOutcome(true, "dispatched")
            }
        }
        val guarded = ApprovalRevalidatingActionDispatcher(
            isApprovalCurrent = { approvalCurrent },
            delegate = delegate
        )
        val first = AutomationNode(id = "first", type = AutomationBlockType.LOG_EVENT)
        val second = AutomationNode(id = "second", type = AutomationBlockType.LOG_EVENT)

        assertTrue(guarded.dispatch(first, mapOf("scope" to "test")).executed)
        approvalCurrent = false
        val denied = guarded.dispatch(second, mapOf("scope" to "test"))
        assertFalse(denied.executed)
        assertTrue(denied.message.contains("revoked or invalidated"))
        assertEquals(listOf("first"), dispatched)
    }
}
