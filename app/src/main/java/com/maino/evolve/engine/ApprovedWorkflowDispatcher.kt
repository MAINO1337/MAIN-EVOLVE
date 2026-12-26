package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class WorkflowDispatchResult(
    val admission: WorkflowAdmissionDecision,
    val execution: SafeFlowExecutionResult? = null,
    val throttleReason: String? = null,
    val runId: String? = null,
    val journalWarning: String? = null
) {
    val started: Boolean get() = admission.admitted && throttleReason == null && execution != null
}

/**
 * The approved dispatch boundary for local flow execution.
 * Admission, per-workflow concurrency reservation, journal start and loop/cooldown
 * guards all run before the runtime can execute any node.
 */
class ApprovedWorkflowDispatcher(
    private val runtimeProvider: (AutomationFlow) -> AutomationFlowRuntime,
    private val guard: WorkflowExecutionGuard = WorkflowExecutionGuard(),
    private val journal: WorkflowExecutionJournal? = null
) {
    constructor(
        runtime: AutomationFlowRuntime,
        guard: WorkflowExecutionGuard = WorkflowExecutionGuard(),
        journal: WorkflowExecutionJournal? = null
    ) : this({ runtime }, guard, journal)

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

        var runId: String? = null
        var runtimeInvocationStarted = false
        try {
            val throttle = guard.canExecute(
                workflowId = request.workflowId,
                cooldownMillis = cooldownMillis,
                manualRun = request.manualInvocation,
                nowMillis = request.nowMillis
            )
            if (!throttle.allowed) return WorkflowDispatchResult(admission, throttleReason = throttle.reason)

            if (journal != null) {
                runId = try {
                    journal.begin(request.workflowId, flow.name, trigger)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    return WorkflowDispatchResult(
                        admission,
                        throttleReason = "Execution history could not be started: ${failure.message ?: failure.javaClass.simpleName}"
                    )
                }
            }

            // Construct the runtime before consuming the cooldown/loop window. A
            // provider failure is a failed start, not an attempted execution.
            val runtime = runtimeProvider(flow)

            // Record the admitted attempt immediately before invoking the runtime so
            // repeated triggers cannot race through the in-memory loop guard.
            guard.recordExecution(request.workflowId, request.nowMillis)
            runtimeInvocationStarted = true
            val result = runtime.execute(flow, trigger, initialVariables)
            var journalWarning: String? = null
            if (runId != null) {
                try {
                    journal?.finish(
                        runId = runId,
                        state = if (result.completed) WorkflowRunTerminalState.COMPLETED else WorkflowRunTerminalState.BLOCKED,
                        trace = result.trace,
                        blockedReason = result.blockedReason
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    journalWarning = "Run executed, but terminal history update failed: ${failure.message ?: failure.javaClass.simpleName}"
                }
            }
            return WorkflowDispatchResult(admission, execution = result, runId = runId, journalWarning = journalWarning)
        } catch (cancelled: CancellationException) {
            if (runId != null && journal != null) {
                withContext(NonCancellable) {
                    runCatching {
                        journal?.finish(
                            runId = runId,
                            state = WorkflowRunTerminalState.CANCELLED,
                            trace = listOf("Run cancelled before completion.")
                        )
                    }
                }
            }
            throw cancelled
        } catch (failure: Exception) {
            val reason = failure.message ?: failure.javaClass.simpleName
            if (runId != null && journal != null) {
                runCatching {
                    journal?.finish(
                        runId = runId,
                        state = WorkflowRunTerminalState.BLOCKED,
                        trace = listOf("Execution failed: $reason"),
                        blockedReason = reason
                    )
                }
            }
            return WorkflowDispatchResult(
                admission,
                execution = SafeFlowExecutionResult(
                    completed = false,
                    trace = listOf("BLOCKED: $reason"),
                    variables = initialVariables,
                    blockedReason = reason
                ),
                throttleReason = if (runtimeInvocationStarted) null else "Runtime could not start: $reason",
                runId = runId
            )
        } finally {
            synchronized(activeExecutions) {
                val remaining = (activeExecutions[request.workflowId] ?: 1) - 1
                if (remaining <= 0) activeExecutions.remove(request.workflowId)
                else activeExecutions[request.workflowId] = remaining
            }
        }
    }
}
