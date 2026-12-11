package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workflow_executions",
    indices = [Index(value = ["workflowId", "eventId", "triggerNodeId"], unique = true)]
)
data class WorkflowExecutionRecord(
    @PrimaryKey val executionId: String,
    val workflowId: String,
    val eventId: String,
    val triggerNodeId: String,
    val status: String = STATUS_CLAIMED,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val outcome: String = ""
) {
    companion object {
        const val STATUS_CLAIMED = "CLAIMED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_INTERRUPTED = "INTERRUPTED"
    }
}
