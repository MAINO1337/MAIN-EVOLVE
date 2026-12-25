package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowScheduleDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: WorkflowScheduleRecord)

    @Query("SELECT * FROM workflow_schedule_records WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): WorkflowScheduleRecord?

    @Query("SELECT * FROM workflow_schedule_records WHERE state IN ('SCHEDULED', 'RUNNING') ORDER BY nextRunAtMillis")
    fun observeActive(): Flow<List<WorkflowScheduleRecord>>

    /** Compare-and-set claim prevents duplicate workers from dispatching one schedule. */
    @Query("UPDATE workflow_schedule_records SET state = 'RUNNING', updatedAtMillis = :now WHERE id = :id AND nextRunAtMillis <= :now AND ((state = 'SCHEDULED') OR (state = 'RUNNING' AND updatedAtMillis <= :staleBefore))")
    suspend fun claimIfDue(id: String, now: Long, staleBefore: Long): Int

    @Query("UPDATE workflow_schedule_records SET state = 'SCHEDULED', nextRunAtMillis = :nextRunAt, completedRuns = :completedRuns, updatedAtMillis = :now, lastRunId = :runId, lastFailure = '' WHERE id = :id AND state = 'RUNNING'")
    suspend fun rescheduleAfterSuccess(id: String, nextRunAt: Long, completedRuns: Int, now: Long, runId: String?): Int

    @Query("UPDATE workflow_schedule_records SET state = :terminalState, completedRuns = :completedRuns, updatedAtMillis = :now, lastRunId = :runId, lastFailure = :failure WHERE id = :id AND state = 'RUNNING'")
    suspend fun finish(id: String, terminalState: String, completedRuns: Int, now: Long, runId: String?, failure: String): Int

    @Query("UPDATE workflow_schedule_records SET state = 'SCHEDULED', updatedAtMillis = :now WHERE id = :id AND state = 'RUNNING'")
    suspend fun releaseInterruptedClaim(id: String, now: Long): Int

    @Query("UPDATE workflow_schedule_records SET state = 'CANCELLED', updatedAtMillis = :now WHERE id = :id AND state IN ('SCHEDULED', 'RUNNING')")
    suspend fun cancel(id: String, now: Long): Int

    /**
     * Returns rows that startup can safely enqueue: scheduled work and RUNNING
     * claims whose worker lease has expired. Fresh RUNNING claims remain untouched.
     */
    @Query("SELECT * FROM workflow_schedule_records WHERE state = 'SCHEDULED' OR (state = 'RUNNING' AND updatedAtMillis <= :staleBefore) ORDER BY nextRunAtMillis")
    suspend fun getRecoverable(staleBefore: Long): List<WorkflowScheduleRecord>
}
