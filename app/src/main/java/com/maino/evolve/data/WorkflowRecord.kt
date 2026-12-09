package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workflow_records")
data class WorkflowRecord(
    @PrimaryKey val id: String,
    val name: String,
    val steps: String,
    val createdAt: Long,
    val status: String = "DRAFT",
    val generation: Int = 0,
    val parentIds: String = ""
)
