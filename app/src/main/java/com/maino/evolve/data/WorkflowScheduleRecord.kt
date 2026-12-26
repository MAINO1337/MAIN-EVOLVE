package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workflow_schedule_records",
    indices = [Index("workflowId"), Index("state"), Index("nextRunAtMillis")]
)
data class WorkflowScheduleRecord(
    @PrimaryKey val id: String,
    val workflowId: String,
    val nextRunAtMillis: Long,
    val intervalMillis: Long = 0L,
    val maximumRuns: Int = 1,
    val completedRuns: Int = 0,
    val state: String = SCHEDULED,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastRunId: String? = null,
    val lastFailure: String = ""
) {
    companion object {
        const val SCHEDULED = "SCHEDULED"
        const val RUNNING = "RUNNING"
        const val COMPLETED = "COMPLETED"
        const val BLOCKED = "BLOCKED"
        const val CANCELLED = "CANCELLED"
    }
}
