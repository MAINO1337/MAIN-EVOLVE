package com.maino.evolve.engine

/**
 * Pure admission policy for scheduler/manual dispatch.
 *
 * Approval is necessary but never sufficient: trigger state, timing, concurrency,
 * runtime capability and explicit user intent are evaluated independently.
 * This class performs no scheduling or device side effects.
 */
data class WorkflowAdmissionRequest(
    val workflowId: String,
    val lifecycleStatus: String,
    val manualInvocation: Boolean,
    val triggerEnabled: Boolean,
    val triggerMatched: Boolean,
    val nowMillis: Long,
    val nextEligibleAtMillis: Long = 0L,
    val activeExecutionCount: Int = 0,
    val maximumConcurrentExecutions: Int = 1,
    val requiresExternalCapability: Boolean = false,
    val externalCapabilityGranted: Boolean = false,
    val userApprovalCurrent: Boolean = false
)

data class WorkflowAdmissionDecision(
    val admitted: Boolean,
    val code: Code,
    val reason: String
) {
    enum class Code {
        ADMITTED,
        INVALID_REQUEST,
        NOT_APPROVED,
        APPROVAL_REQUIRED,
        TRIGGER_DISABLED,
        TRIGGER_NOT_MATCHED,
        NOT_YET_ELIGIBLE,
        CONCURRENCY_LIMIT,
        CAPABILITY_UNAVAILABLE
    }
}

/** Deterministic, side-effect-free admission gate shared by future dispatch paths. */
object WorkflowAdmissionPolicy {
    fun evaluate(request: WorkflowAdmissionRequest): WorkflowAdmissionDecision {
        if (request.workflowId.isBlank() ||
            request.nowMillis <= 0L ||
            request.nextEligibleAtMillis < 0L ||
            request.activeExecutionCount < 0 ||
            request.maximumConcurrentExecutions < 1
        ) {
            return deny(WorkflowAdmissionDecision.Code.INVALID_REQUEST, "Invalid workflow identity, clock, timing or concurrency input.")
        }

        if (request.lifecycleStatus != "APPROVED") {
            return deny(WorkflowAdmissionDecision.Code.NOT_APPROVED, "Workflow must complete the review and approval lifecycle before dispatch.")
        }
        if (!request.userApprovalCurrent) {
            return deny(WorkflowAdmissionDecision.Code.APPROVAL_REQUIRED, "A current explicit user approval is required for this dispatch.")
        }
        if (!request.manualInvocation && !request.triggerEnabled) {
            return deny(WorkflowAdmissionDecision.Code.TRIGGER_DISABLED, "Automatic trigger is disabled.")
        }
        if (!request.manualInvocation && !request.triggerMatched) {
            return deny(WorkflowAdmissionDecision.Code.TRIGGER_NOT_MATCHED, "No configured trigger condition matched.")
        }
        if (request.nowMillis < request.nextEligibleAtMillis) {
            return deny(WorkflowAdmissionDecision.Code.NOT_YET_ELIGIBLE, "Workflow cooldown or scheduled start time has not elapsed.")
        }
        if (request.activeExecutionCount >= request.maximumConcurrentExecutions) {
            return deny(WorkflowAdmissionDecision.Code.CONCURRENCY_LIMIT, "Maximum concurrent execution count has been reached.")
        }
        if (request.requiresExternalCapability && !request.externalCapabilityGranted) {
            return deny(WorkflowAdmissionDecision.Code.CAPABILITY_UNAVAILABLE, "Required Android capability is unavailable or not authorised.")
        }

        return WorkflowAdmissionDecision(
            admitted = true,
            code = WorkflowAdmissionDecision.Code.ADMITTED,
            reason = if (request.manualInvocation) "Approved manual invocation admitted." else "Approved automatic trigger admitted."
        )
    }

    private fun deny(code: WorkflowAdmissionDecision.Code, reason: String) =
        WorkflowAdmissionDecision(admitted = false, code = code, reason = reason)
}
