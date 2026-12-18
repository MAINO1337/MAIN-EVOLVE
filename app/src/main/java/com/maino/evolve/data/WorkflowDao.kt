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

    @Query("SELECT * FROM workflow_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WorkflowRecord>>

    @Query("SELECT * FROM workflow_records WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): WorkflowRecord?

    @Query("UPDATE workflow_records SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String): Int

    /**
     * Commit approval only if the exact workflow snapshot assessed by the
     * approval engine is still the one stored. This closes the edit/approve race.
     */
    @Query("UPDATE workflow_records SET status = 'APPROVED' WHERE id = :id AND name = :expectedName AND steps = :expectedSteps")
    suspend fun approveIfUnchanged(id: String, expectedName: String, expectedSteps: String): Int

    @Query("DELETE FROM workflow_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM workflow_records")
    fun observeCount(): Flow<Int>
}
