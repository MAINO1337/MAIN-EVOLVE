package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "workflow_approvals", indices = [Index(value = ["status", "approvedAt"])])
data class WorkflowApprovalRecord(
    @PrimaryKey val workflowId: String,
    val scopeFingerprint: String,
    val approvedAt: Long,
    val approvedCapabilities: String,
    val status: String = STATUS_ACTIVE,
    val revokedAt: Long? = null
) {
    companion object {
        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_REVOKED = "REVOKED"
    }
}
