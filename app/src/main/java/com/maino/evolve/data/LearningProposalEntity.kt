package com.maino.evolve.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Durable, reviewable automation proposal. The JSON payload is a versioned domain snapshot. */
@Entity(
    tableName = "learning_proposals",
    indices = [Index(value = ["status", "createdAt"])]
)
data class LearningProposalEntity(
    @PrimaryKey val id: String,
    val patternId: String,
    val title: String,
    val explanation: String,
    val proposalJson: String,
    val confidence: Float,
    val riskLevel: String,
    val support: Int,
    val createdAt: Long,
    val status: String = "PENDING"
)
