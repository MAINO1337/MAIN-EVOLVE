package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workflow_executions")
data class WorkflowExecutionRecord(
    @PrimaryKey val id: String,
    val workflowId: String,
    val workflowName: String,
    val trigger: String,
    val startedAt: Long,
    val finishedAt: Long,
    val completed: Boolean,
    val trace: String,
    val blockedReason: String = ""
)
