package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workflow_run_records",
    indices = [Index("workflowId"), Index("updatedAt")]
)
data class WorkflowRunRecord(
    @PrimaryKey val id: String,
    val workflowId: String,
    val workflowName: String,
    val trigger: String,
    val state: String,
    val startedAt: Long,
    val updatedAt: Long,
    val finishedAt: Long? = null,
    val trace: String = "",
    val blockedReason: String = ""
) {
    companion object {
        const val RUNNING = "RUNNING"
        const val COMPLETED = "COMPLETED"
        const val BLOCKED = "BLOCKED"
        const val CANCELLED = "CANCELLED"
        const val INTERRUPTED = "INTERRUPTED"
        const val MAX_TRACE_LENGTH = 12_000
    }
}
