package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowExecutionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(record: WorkflowExecutionRecord): Long

    @Query("SELECT * FROM workflow_executions WHERE executionId = :executionId LIMIT 1")
    suspend fun find(executionId: String): WorkflowExecutionRecord?

    @Query("SELECT * FROM workflow_executions ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<WorkflowExecutionRecord>>

    @Query("UPDATE workflow_executions SET status = 'RUNNING' WHERE executionId = :executionId AND status = 'CLAIMED'")
    suspend fun markRunning(executionId: String): Int

    @Query("UPDATE workflow_executions SET status = 'COMPLETED', finishedAt = :finishedAt, outcome = :outcome WHERE executionId = :executionId AND status = 'RUNNING'")
    suspend fun markCompleted(executionId: String, finishedAt: Long, outcome: String): Int

    @Query("UPDATE workflow_executions SET status = 'FAILED', finishedAt = :finishedAt, outcome = :outcome WHERE executionId = :executionId AND status IN ('CLAIMED', 'RUNNING')")
    suspend fun markFailed(executionId: String, finishedAt: Long, outcome: String): Int

    @Query("UPDATE workflow_executions SET status = 'INTERRUPTED', finishedAt = :finishedAt, outcome = 'Process stopped before completion' WHERE status IN ('CLAIMED', 'RUNNING') AND startedAt < :cutoff")
    suspend fun interruptStale(finishedAt: Long, cutoff: Long): Int

    @Query("DELETE FROM workflow_executions WHERE startedAt < :cutoff AND status IN ('COMPLETED', 'FAILED', 'INTERRUPTED')")
    suspend fun pruneFinishedBefore(cutoff: Long): Int
}
