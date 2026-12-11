package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class WorkflowRepository(
    private val dao: WorkflowDao,
    private val approvalDao: WorkflowApprovalDao? = null
) {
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

    suspend fun saveFlow(flow: AutomationFlow) {
        // Editing a flow invalidates prior consent before the new draft is persisted.
        approvalDao?.delete(flow.id)
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = flow.name.take(80),
                steps = AutomationFlowCodec.encode(flow),
                createdAt = System.currentTimeMillis(),
                status = "DRAFT"
            )
        )
    }

    suspend fun delete(id: String) {
        approvalDao?.delete(id)
        dao.deleteById(id)
    }
}
