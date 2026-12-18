package com.maino.evolve.engine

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
