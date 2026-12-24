package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Durable lifecycle journal for interactive local runs.
 * A RUNNING record is never replayed automatically after process death:
 * the runtime has no checkpoint contract, so recovery marks it INTERRUPTED.
 */
class WorkflowRunJournal(private val dao: WorkflowRunDao) {
    fun observeRecent(): Flow<List<WorkflowRunRecord>> = dao.observeRecent()

    suspend fun recoverInterrupted(now: Long = System.currentTimeMillis()): Int =
        dao.markInterrupted(now.coerceAtLeast(1L))

    /**
     * Scheduled workers may restart independently of the Activity. Recover only stale
     * SCHEDULED journal rows; never mark a currently executing MANUAL run interrupted.
     */
    suspend fun recoverStaleScheduled(
        now: Long = System.currentTimeMillis(),
        staleAfterMillis: Long = 15L * 60L * 1000L
    ): Int {
        require(staleAfterMillis > 0L)
        val timestamp = now.coerceAtLeast(1L)
        return dao.markStaleScheduledInterrupted(timestamp, (timestamp - staleAfterMillis).coerceAtLeast(0L))
    }

    suspend fun begin(
        workflowId: String,
        workflowName: String,
        trigger: String,
        now: Long = System.currentTimeMillis()
    ): String {
        require(workflowId.isNotBlank()) { "workflowId must not be blank." }
        require(workflowName.isNotBlank()) { "workflowName must not be blank." }
        require(trigger.isNotBlank()) { "trigger must not be blank." }
        val timestamp = now.coerceAtLeast(1L)
        val id = UUID.randomUUID().toString()
        dao.insert(
            WorkflowRunRecord(
                id = id,
                workflowId = workflowId,
                workflowName = workflowName.take(160),
                trigger = trigger.take(80),
                state = WorkflowRunRecord.RUNNING,
                startedAt = timestamp,
                updatedAt = timestamp
            )
        )
        return id
    }

    suspend fun finish(
        id: String,
        state: String,
        trace: List<String>,
        blockedReason: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        require(state in setOf(
            WorkflowRunRecord.COMPLETED,
            WorkflowRunRecord.BLOCKED,
            WorkflowRunRecord.CANCELLED
        )) { "A run can only finish in a terminal state." }
        val timestamp = now.coerceAtLeast(1L)
        return dao.finishIfRunning(
            id = id,
            state = state,
            updatedAt = timestamp,
            finishedAt = timestamp,
            trace = trace.joinToString("\n").take(WorkflowRunRecord.MAX_TRACE_LENGTH),
            blockedReason = blockedReason.orEmpty().take(500)
        ) == 1
    }

    suspend fun prune(now: Long = System.currentTimeMillis(), retentionMillis: Long = 30L * 24 * 60 * 60 * 1000): Int {
        require(retentionMillis > 0L)
        val cutoff = (now - retentionMillis).coerceAtLeast(0L)
        return dao.pruneBefore(cutoff)
    }
}
