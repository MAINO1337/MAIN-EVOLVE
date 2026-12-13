package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "autonomous_action_records")
data class AutonomousActionRecord(
    @PrimaryKey val id: String,
    val actionType: String,
    val title: String,
    val status: String,
    val detail: String,
    val createdAt: Long,
    val completedAt: Long? = null,
    val workflowId: String? = null,
    val requiresApproval: Boolean = false
)
