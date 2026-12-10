package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowApprovalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: WorkflowApprovalRecord)

    @Query("SELECT * FROM workflow_approvals WHERE workflowId = :workflowId LIMIT 1")
    suspend fun find(workflowId: String): WorkflowApprovalRecord?

    @Query("SELECT * FROM workflow_approvals WHERE status = 'ACTIVE' ORDER BY approvedAt DESC")
    fun observeActive(): Flow<List<WorkflowApprovalRecord>>

    @Query("SELECT * FROM workflow_approvals WHERE status = 'ACTIVE' ORDER BY approvedAt DESC")
    suspend fun getActive(): List<WorkflowApprovalRecord>

    @Query("UPDATE workflow_approvals SET status = 'REVOKED', revokedAt = :revokedAt WHERE workflowId = :workflowId AND status = 'ACTIVE'")
    suspend fun revoke(workflowId: String, revokedAt: Long): Int

    @Query("DELETE FROM workflow_approvals WHERE workflowId = :workflowId")
    suspend fun delete(workflowId: String)
}
