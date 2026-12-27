package com.maino.evolve.engine

enum class WorkflowRunTerminalState {
    COMPLETED,
    BLOCKED,
    CANCELLED
}

/** Storage boundary used by the dispatcher without coupling the engine to Room. */
interface WorkflowExecutionJournal {
    suspend fun begin(workflowId: String, workflowName: String, trigger: String): String

    suspend fun finish(
        runId: String,
        state: WorkflowRunTerminalState,
        trace: List<String>,
        blockedReason: String? = null
    )
}
