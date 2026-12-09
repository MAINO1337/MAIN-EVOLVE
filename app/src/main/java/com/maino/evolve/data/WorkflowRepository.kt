package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class WorkflowRepository(private val dao: WorkflowDao) {
    fun observeWorkflows(): Flow<List<WorkflowRecord>> = dao.observeAll()

    suspend fun createStarterWorkflow() {
        saveDraft("Network recovery study",
            listOf("TRIGGER:NETWORK_LOST", "CHECK_NETWORK", "RECORD_EVENT", "END"))
    }

    suspend fun saveDraft(name: String, steps: List<String>) {
        dao.upsert(
            WorkflowRecord(
                id = UUID.randomUUID().toString(),
                name = name.take(80),
                steps = steps.joinToString("\n"),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}
