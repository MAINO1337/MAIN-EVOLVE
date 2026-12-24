package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationFlow

data class WorkflowDispatchResult(
    val admission: WorkflowAdmissionDecision,
    val execution: SafeFlowExecutionResult? = null,
    val throttleReason: String? = null
) {
    val started: Boolean get() = admission.admitted && throttleReason == null && execution != null
}

/**
 * The approved dispatch boundary for local flow execution.
 * Admission, per-workflow concurrency reservation and loop/cooldown guards run
 * before the runtime can execute any node.
 */
class ApprovedWorkflowDispatcher(
    private val runtime: AutomationFlowRuntime,
    private val guard: WorkflowExecutionGuard = WorkflowExecutionGuard()
) {
    private val activeExecutions = mutableMapOf<String, Int>()

    suspend fun dispatch(
        request: WorkflowAdmissionRequest,
        flow: AutomationFlow,
        trigger: String,
        initialVariables: Map<String, String> = emptyMap(),
        cooldownMillis: Long = 0L
    ): WorkflowDispatchResult {
        val admission = WorkflowAdmissionPolicy.evaluate(request)
        if (!admission.admitted) return WorkflowDispatchResult(admission)

        val reservation = synchronized(activeExecutions) {
            val active = activeExecutions[request.workflowId] ?: 0
            if (active >= request.maximumConcurrentExecutions) {
                false
            } else {
                activeExecutions[request.workflowId] = active + 1
                true
            }
        }
        if (!reservation) return WorkflowDispatchResult(
            admission, throttleReason = "Maximum concurrent executions reached for this workflow."
        )

        try {
            val throttle = guard.canExecute(
                workflowId = request.workflowId,
                cooldownMillis = cooldownMillis,
                manualRun = request.manualInvocation,
                nowMillis = request.nowMillis
            )
            if (!throttle.allowed) return WorkflowDispatchResult(admission, throttleReason = throttle.reason)

            // Record the admitted attempt before execution so repeated triggers cannot
            // race through the in-memory loop guard while a flow is still running.
            guard.recordExecution(request.workflowId, request.nowMillis)
            val result = runtime.execute(flow, trigger, initialVariables)
            return WorkflowDispatchResult(admission, execution = result)
        } finally {
            synchronized(activeExecutions) {
                val remaining = (activeExecutions[request.workflowId] ?: 1) - 1
                if (remaining <= 0) activeExecutions.remove(request.workflowId)
                else activeExecutions[request.workflowId] = remaining
            }
        }
    }
}
