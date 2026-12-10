package com.maino.evolve.data

import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow

/**
 * Durable execution journal. A unique workflow/event/trigger tuple prevents
 * repeated delivery of the same device event from starting duplicate runs.
 */
class WorkflowExecutionRepository(private val dao: WorkflowExecutionDao) {
    fun observeRecent(limit: Int = 100): Flow<List<WorkflowExecutionRecord>> =
        dao.observeRecent(limit.coerceIn(1, 500))

    suspend fun claim(workflowId: String, eventId: String, triggerNodeId: String, now: Long = System.currentTimeMillis()): String? {
        if (workflowId.isBlank() || eventId.isBlank() || triggerNodeId.isBlank()) return null
        val key = executionKey(workflowId, eventId, triggerNodeId)
        val inserted = dao.insertIfAbsent(
            WorkflowExecutionRecord(
                executionId = key,
                workflowId = workflowId,
                eventId = eventId,
                triggerNodeId = triggerNodeId,
                startedAt = now
            )
        )
        return key.takeIf { inserted != -1L }
    }

    suspend fun markRunning(executionId: String): Boolean =
        dao.markRunning(executionId) == 1

    suspend fun complete(executionId: String, outcome: String, now: Long = System.currentTimeMillis()): Boolean =
        dao.markCompleted(executionId, now, outcome.take(MAX_OUTCOME_LENGTH)) == 1

    suspend fun fail(executionId: String, reason: String, now: Long = System.currentTimeMillis()): Boolean =
        dao.markFailed(executionId, now, reason.take(MAX_OUTCOME_LENGTH)) == 1

    suspend fun recoverInterrupted(
        staleAfterMillis: Long = DEFAULT_STALE_AFTER_MILLIS,
        now: Long = System.currentTimeMillis()
    ): Int {
        val boundedAge = staleAfterMillis.coerceIn(MIN_STALE_AFTER_MILLIS, MAX_STALE_AFTER_MILLIS)
        return dao.interruptStale(now, now - boundedAge)
    }

    suspend fun prune(retentionMillis: Long = DEFAULT_RETENTION_MILLIS, now: Long = System.currentTimeMillis()): Int {
        val boundedRetention = retentionMillis.coerceIn(MIN_RETENTION_MILLIS, MAX_RETENTION_MILLIS)
        return dao.pruneFinishedBefore(now - boundedRetention)
    }

    companion object {
        const val DEFAULT_STALE_AFTER_MILLIS = 15 * 60 * 1000L
        const val DEFAULT_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000
        private const val MIN_STALE_AFTER_MILLIS = 60_000L
        private const val MAX_STALE_AFTER_MILLIS = 24L * 60 * 60 * 1000
        private const val MIN_RETENTION_MILLIS = 24L * 60 * 60 * 1000
        private const val MAX_RETENTION_MILLIS = 365L * 24 * 60 * 60 * 1000
        private const val MAX_OUTCOME_LENGTH = 1000

        fun executionKey(workflowId: String, eventId: String, triggerNodeId: String): String {
            val canonical = "$workflowId|$eventId|$triggerNodeId"
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
