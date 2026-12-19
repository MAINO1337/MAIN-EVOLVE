package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationNode

/**
 * Central fail-closed admission policy for real Android workflow execution.
 *
 * A workflow may execute only when live execution is enabled by the application
 * release configuration AND a current, explicitly persisted user approval is
 * supplied. Persisted approval lookup is now wired into the worker, but the
 * release flag remains false until runtime instrumentation and permission audits pass.
 */
internal object WorkflowExecutionAdmission {
    fun denialReason(
        liveExecutionEnabled: Boolean,
        explicitlyApproved: Boolean
    ): String? = when {
        !liveExecutionEnabled ->
            "Live workflow execution is disabled until the approval and release gates are complete."
        !explicitlyApproved ->
            "Workflow has not received explicit user approval."
        else -> null
    }
}

/**
 * Rechecks the persisted approval immediately before every device-side action.
 * This is a second boundary after worker admission: revocation or graph edits
 * during a run stop subsequent actions instead of allowing the rest of the flow.
 */
internal interface ApprovalAwareWorkflowActionDispatcher {
    fun dispatch(
        node: AutomationNode,
        variables: Map<String, String>,
        isApprovalCurrent: () -> Boolean
    ): WorkflowActionOutcome
}

internal class ApprovalRevalidatingActionDispatcher(
    private val isApprovalCurrent: () -> Boolean,
    private val delegate: ContextualWorkflowActionDispatcher
) : ContextualWorkflowActionDispatcher {
    override fun dispatch(
        node: AutomationNode,
        variables: Map<String, String>
    ): WorkflowActionOutcome {
        if (!isApprovalCurrent()) {
            return WorkflowActionOutcome(
                executed = false,
                message = "Workflow approval was revoked or invalidated before this action."
            )
        }
        return if (delegate is ApprovalAwareWorkflowActionDispatcher) {
            delegate.dispatch(node, variables, isApprovalCurrent)
        } else {
            delegate.dispatch(node, variables)
        }
    }
}
