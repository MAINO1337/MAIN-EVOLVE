package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationNode

/** Central fail-closed policy for live dispatch and automatic-trigger admission. */
internal object WorkflowExecutionAdmission {
    const val AUTOMATIC_WINDOW_MILLIS = 15_000L
    const val MAX_AUTOMATIC_ATTEMPTS_PER_WORKFLOW = 3
    const val MAX_AUTOMATIC_ATTEMPTS_GLOBAL = 6

    fun denialReason(liveExecutionEnabled: Boolean, explicitlyApproved: Boolean): String? = when {
        !liveExecutionEnabled ->
            "Live workflow execution is disabled until the approval and release gates are complete."
        !explicitlyApproved -> "Workflow has not received explicit user approval."
        else -> null
    }

    /** Called inside the same Room transaction that inserts the execution reservation. */
    fun automaticThrottleReason(workflowAttemptsInWindow: Int, totalAttemptsInWindow: Int): String? = when {
        workflowAttemptsInWindow >= MAX_AUTOMATIC_ATTEMPTS_PER_WORKFLOW ->
            "Automatic trigger loop protection: workflow exceeded $MAX_AUTOMATIC_ATTEMPTS_PER_WORKFLOW attempts in ${AUTOMATIC_WINDOW_MILLIS / 1_000} seconds."
        totalAttemptsInWindow >= MAX_AUTOMATIC_ATTEMPTS_GLOBAL ->
            "Automatic trigger loop protection: device exceeded $MAX_AUTOMATIC_ATTEMPTS_GLOBAL attempts in ${AUTOMATIC_WINDOW_MILLIS / 1_000} seconds."
        else -> null
    }
}

/** Rechecks persisted approval immediately before every device-side action. */
interface ApprovalAwareWorkflowActionDispatcher {
    fun dispatch(node: AutomationNode, variables: Map<String, String>, isApprovalCurrent: () -> Boolean): WorkflowActionOutcome
}

internal class ApprovalRevalidatingActionDispatcher(
    private val isApprovalCurrent: () -> Boolean,
    private val delegate: ContextualWorkflowActionDispatcher
) : ContextualWorkflowActionDispatcher {
    override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
        if (!isApprovalCurrent()) {
            return WorkflowActionOutcome(false, "Workflow approval was revoked or invalidated before this action.")
        }
        return if (delegate is ApprovalAwareWorkflowActionDispatcher) {
            delegate.dispatch(node, variables, isApprovalCurrent)
        } else delegate.dispatch(node, variables)
    }
}
