package com.maino.evolve.engine

/** In-memory throttle for a future, separately approved workflow runtime. */
data class ExecutionGuardDecision(val allowed: Boolean, val reason: String)

class WorkflowExecutionGuard(
    private val loopWindowMillis: Long = DEFAULT_LOOP_WINDOW_MILLIS,
    private val maximumChainSize: Int = DEFAULT_MAXIMUM_CHAIN_SIZE,
    private val maximumSameWorkflowRuns: Int = DEFAULT_SAME_WORKFLOW_RUNS,
    private val historyLimit: Int = DEFAULT_HISTORY_LIMIT
) {
    private val lastExecutionByWorkflow = mutableMapOf<String, Long>()
    private val executionHistory = ArrayDeque<Pair<String, Long>>()
    private var latestRecordedTimestamp = 0L

    init {
        require(loopWindowMillis > 0L)
        require(maximumChainSize >= 2)
        require(maximumSameWorkflowRuns >= 1)
        require(historyLimit >= maximumChainSize)
    }

    @Synchronized
    fun canExecute(workflowId: String, cooldownMillis: Long, manualRun: Boolean, nowMillis: Long): ExecutionGuardDecision {
        if (workflowId.isBlank()) return ExecutionGuardDecision(false, "Workflow ID is blank.")
        if (cooldownMillis < 0L || nowMillis <= 0L) return ExecutionGuardDecision(false, "Invalid cooldown or clock value.")
        if (nowMillis < latestRecordedTimestamp) {
            return ExecutionGuardDecision(false, "Clock moved backwards; automatic run held.")
        }
        if (manualRun) return ExecutionGuardDecision(true, "Manual invocation accepted by throttle.")

        val last = lastExecutionByWorkflow[workflowId]
        if (last != null) {
            val elapsed = nowMillis - last
            if (elapsed < cooldownMillis) {
                return ExecutionGuardDecision(false, "Cooldown active for ${cooldownMillis - elapsed} ms.")
            }
        }

        prune(nowMillis)
        val sameWorkflowRuns = executionHistory.count { it.first == workflowId }
        if (sameWorkflowRuns >= maximumSameWorkflowRuns || executionHistory.size >= maximumChainSize) {
            return ExecutionGuardDecision(false, "Automatic trigger loop protection activated.")
        }
        return ExecutionGuardDecision(true, "Automatic invocation passed throttle checks.")
    }

    /**
     * Checks and records an invocation under one monitor, preventing two callers from
     * both passing the throttle before either records its execution.
     *
     * Call this at the final in-process admission boundary. It does not grant Android
     * permissions or replace the separate approval/execution safety gate.
     */
    @Synchronized
    fun authorizeAndRecord(
        workflowId: String,
        cooldownMillis: Long,
        manualRun: Boolean,
        nowMillis: Long
    ): ExecutionGuardDecision {
        val decision = canExecute(workflowId, cooldownMillis, manualRun, nowMillis)
        if (!decision.allowed) return decision

        return try {
            recordExecution(workflowId, nowMillis)
            decision
        } catch (exception: IllegalArgumentException) {
            ExecutionGuardDecision(false, exception.message ?: "Execution timestamp rejected.")
        }
    }

    @Synchronized
    fun recordExecution(workflowId: String, nowMillis: Long) {
        require(workflowId.isNotBlank()) { "workflowId must not be blank." }
        require(nowMillis > 0L) { "nowMillis must be positive." }
        require(nowMillis >= latestRecordedTimestamp) { "Execution timestamps must be monotonic." }
        latestRecordedTimestamp = nowMillis
        lastExecutionByWorkflow[workflowId] = nowMillis
        executionHistory.addLast(workflowId to nowMillis)
        prune(nowMillis)
        while (executionHistory.size > historyLimit) executionHistory.removeFirst()
    }

    @Synchronized
    fun reset() {
        lastExecutionByWorkflow.clear()
        executionHistory.clear()
        latestRecordedTimestamp = 0L
    }

    private fun prune(nowMillis: Long) {
        while (executionHistory.isNotEmpty()) {
            val timestamp = executionHistory.first().second
            if (nowMillis >= timestamp && nowMillis - timestamp > loopWindowMillis) executionHistory.removeFirst()
            else break
        }
    }

    companion object {
        const val DEFAULT_LOOP_WINDOW_MILLIS = 15_000L
        const val DEFAULT_MAXIMUM_CHAIN_SIZE = 6
        const val DEFAULT_SAME_WORKFLOW_RUNS = 3
        const val DEFAULT_HISTORY_LIMIT = 64
    }
}
