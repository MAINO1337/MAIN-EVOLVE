package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowExecutionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: WorkflowExecutionRecord)

    @Query("SELECT * FROM workflow_executions ORDER BY startedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<WorkflowExecutionRecord>>

    @Query("SELECT * FROM workflow_executions WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): WorkflowExecutionRecord?

    @Query("SELECT * FROM workflow_executions WHERE blockedReason = 'RUNNING'")
    suspend fun findRunning(): List<WorkflowExecutionRecord>

    @Query("SELECT COUNT(*) FROM workflow_executions WHERE workflowId = :workflowId AND trigger != 'MANUAL' AND startedAt >= :since AND blockedReason != 'THROTTLED'")
    suspend fun countAutomaticAttemptsForWorkflowSince(workflowId: String, since: Long): Int

    @Query("SELECT COUNT(*) FROM workflow_executions WHERE trigger != 'MANUAL' AND startedAt >= :since AND blockedReason != 'THROTTLED'")
    suspend fun countAutomaticAttemptsSince(since: Long): Int

    @Query("DELETE FROM workflow_executions WHERE startedAt < :cutoff")
    suspend fun pruneBefore(cutoff: Long)
}
