package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "genome_records")
data class GenomeRecord(
    @PrimaryKey val id: String,
    val genes: String,
    val parentIds: String,
    val generation: Int,
    val fitness: Double,
    val createdAt: Long
)
