package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class AutonomousActionRepository(private val dao: AutonomousActionDao) {
    fun observeRecent(): Flow<List<AutonomousActionRecord>> = dao.observeRecent()

    suspend fun begin(
        actionType: String,
        title: String,
        detail: String,
        workflowId: String? = null,
        requiresApproval: Boolean = false
    ): String {
        require(actionType.isNotBlank() && actionType.length <= 80)
        require(title.isNotBlank() && title.length <= 120)
        require(detail.length <= 1_000)
        val id = UUID.randomUUID().toString()
        dao.upsert(
            AutonomousActionRecord(
                id = id,
                actionType = actionType,
                title = title,
                status = "RUNNING",
                detail = detail,
                createdAt = System.currentTimeMillis(),
                workflowId = workflowId,
                requiresApproval = requiresApproval
            )
        )
        return id
    }

    suspend fun finish(id: String, status: String, detail: String) {
        require(status in setOf("COMPLETE", "FAILED", "CANCELLED", "AWAITING_APPROVAL"))
        require(detail.length <= 1_000)
        val existing = dao.getById(id) ?: return
        dao.upsert(existing.copy(status = status, detail = detail, completedAt = System.currentTimeMillis()))
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}
