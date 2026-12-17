package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(tableName = "workflow_executions", indices = [Index(value = ["startedAt"]), Index(value = ["workflowId"])])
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
