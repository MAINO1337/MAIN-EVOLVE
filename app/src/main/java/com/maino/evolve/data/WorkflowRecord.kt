package com.maino.evolve.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workflow_records")
data class WorkflowRecord(
    @PrimaryKey val id: String,
    val name: String,
    val steps: String,
    val createdAt: Long,
    val status: String = WorkflowStatus.DRAFT,
    val generation: Int = 0,
    val parentIds: String = "",
    @ColumnInfo(defaultValue = "'MANUAL'") val origin: String = WorkflowOrigin.MANUAL,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = createdAt,
    val reviewedAt: Long? = null,
    val approvedAt: Long? = null,
    @ColumnInfo(defaultValue = "''") val userPurpose: String = ""
)

object WorkflowStatus {
    const val DRAFT = "DRAFT"
    const val REVIEWED = "REVIEWED"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
    const val REVOKED = "REVOKED"
    const val ARCHIVED = "ARCHIVED"
}

object WorkflowOrigin {
    const val MANUAL = "MANUAL"
    const val INFERRED = "INFERRED"
    const val IMPORTED = "IMPORTED"
}
