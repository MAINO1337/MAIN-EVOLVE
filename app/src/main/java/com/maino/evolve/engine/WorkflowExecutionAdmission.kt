package com.maino.evolve.engine

/**
 * Central fail-closed admission policy for real Android workflow execution.
 *
 * A workflow may execute only when live execution is enabled by the application
 * release configuration AND an explicit, persisted user approval is supplied.
 * The current worker has not yet been connected to the approval repository, so
 * it must pass false for both inputs until that integration is completed.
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
