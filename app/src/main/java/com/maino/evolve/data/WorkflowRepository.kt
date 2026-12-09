package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class WorkflowRepository(private val dao: WorkflowDao) {
    fun observeWorkflows(): Flow<List<WorkflowRecord>> = dao.observeAll()

    suspend fun createStarterWorkflow() {
        dao.upsert(
            WorkflowRecord(
                id = UUID.randomUUID().toString(),
                name = "Network recovery study",
                steps = listOf("TRIGGER:NETWORK_LOST", "CHECK_NETWORK", "RECORD_EVENT", "END").joinToString("\n"),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}
