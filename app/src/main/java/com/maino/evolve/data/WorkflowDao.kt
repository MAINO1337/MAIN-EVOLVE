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
    suspend fun getById(id: String): WorkflowRecord?

    @Query("UPDATE workflow_records SET name = :name, steps = :steps, userPurpose = :userPurpose, status = 'DRAFT', updatedAt = :now, reviewedAt = NULL, approvedAt = NULL WHERE id = :id AND origin = 'INFERRED' AND status IN ('DRAFT', 'REVIEWED')")
    suspend fun updateInferredDraft(id: String, name: String, steps: String, userPurpose: String, now: Long): Int

    @Query("UPDATE workflow_records SET status = :newStatus, updatedAt = :now, reviewedAt = CASE WHEN :newStatus = 'REVIEWED' THEN :now ELSE reviewedAt END, approvedAt = CASE WHEN :newStatus = 'APPROVED' THEN :now ELSE approvedAt END WHERE id = :id AND origin = 'INFERRED' AND status = :expectedStatus")
    suspend fun transitionStatus(id: String, expectedStatus: String, newStatus: String, now: Long): Int

    @Query("DELETE FROM workflow_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM workflow_records")
    fun observeCount(): Flow<Int>
}
