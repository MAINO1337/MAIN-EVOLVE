package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workflow: WorkflowRecord)

    @Query("SELECT * FROM workflow_records ORDER BY updatedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<WorkflowRecord>>

    @Query("SELECT * FROM workflow_records WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): WorkflowRecord?

    @Query("UPDATE workflow_records SET status = :status, updatedAt = :now, " +
        "reviewedAt = CASE WHEN :status = 'REVIEWED' THEN :now ELSE reviewedAt END, " +
        "approvedAt = CASE WHEN :status = 'APPROVED' THEN :now WHEN :status = 'DRAFT' THEN NULL ELSE approvedAt END " +
        "WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, now: Long): Int

    /**
     * Commit approval only if the exact workflow snapshot assessed by the
     * approval engine is still the one stored. This closes the edit/approve race.
     */
    @Query("UPDATE workflow_records SET status = 'APPROVED', updatedAt = :now, " +
        "reviewedAt = COALESCE(reviewedAt, :now), approvedAt = :now " +
        "WHERE id = :id AND name = :expectedName AND steps = :expectedSteps")
    suspend fun approveIfUnchanged(id: String, expectedName: String, expectedSteps: String, now: Long): Int

    @Query("UPDATE workflow_records SET status = :newStatus, updatedAt = :now, " +
        "reviewedAt = CASE WHEN :newStatus = 'REVIEWED' THEN :now ELSE reviewedAt END, " +
        "approvedAt = CASE WHEN :newStatus = 'APPROVED' THEN :now WHEN :newStatus = 'DRAFT' THEN NULL ELSE approvedAt END " +
        "WHERE id = :id AND origin = 'INFERRED' AND status = :expectedStatus")
    suspend fun transitionStatus(id: String, expectedStatus: String, newStatus: String, now: Long): Int

    @Query("DELETE FROM workflow_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM workflow_records")
    fun observeCount(): Flow<Int>
}
