package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowRunDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: WorkflowRunRecord)

    @Query("UPDATE workflow_run_records SET state = :state, updatedAt = :updatedAt, finishedAt = :finishedAt, trace = :trace, blockedReason = :blockedReason WHERE id = :id AND state = 'RUNNING'")
    suspend fun finishIfRunning(
        id: String,
        state: String,
        updatedAt: Long,
        finishedAt: Long,
        trace: String,
        blockedReason: String
    ): Int

    @Query("UPDATE workflow_run_records SET state = 'INTERRUPTED', updatedAt = :now, finishedAt = :now, blockedReason = 'App process ended before the run reached a terminal state.' WHERE state = 'RUNNING' AND trigger != 'SCHEDULED'")
    suspend fun markInterrupted(now: Long): Int

    @Query("UPDATE workflow_run_records SET state = 'INTERRUPTED', updatedAt = :now, finishedAt = :now, blockedReason = 'Scheduled worker process ended before completion.' WHERE state = 'RUNNING' AND trigger = 'SCHEDULED' AND updatedAt <= :staleBefore")
    suspend fun markStaleScheduledInterrupted(now: Long, staleBefore: Long): Int

    @Query("SELECT * FROM workflow_run_records ORDER BY startedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<WorkflowRunRecord>>

    @Query("SELECT * FROM workflow_run_records WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): WorkflowRunRecord?

    @Query("DELETE FROM workflow_run_records WHERE updatedAt < :cutoff")
    suspend fun pruneBefore(cutoff: Long): Int
}
