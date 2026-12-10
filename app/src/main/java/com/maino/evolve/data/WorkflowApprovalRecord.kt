package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workflow_approvals")
data class WorkflowApprovalRecord(
    @PrimaryKey val workflowId: String,
    val scopeFingerprint: String,
    val approvedAt: Long,
    val approvedCapabilities: String,
    val status: String = "ACTIVE",
    val revokedAt: Long? = null
)
