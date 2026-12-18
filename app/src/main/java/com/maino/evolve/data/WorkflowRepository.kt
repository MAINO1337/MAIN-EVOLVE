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
        val encoded = AutomationFlowCodec.encode(flow)
        val existing = dao.findById(flow.id)
        // Preserve approval only for a byte-identical saved definition. Any edit
        // resets the status to DRAFT, so the old approval cannot authorize it.
        val unchanged = existing?.steps == encoded && existing.name == flow.name.take(80)
        if (existing != null && !unchanged) {
            approvalDao?.revoke(flow.id, System.currentTimeMillis())
        }
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = flow.name.take(80),
                steps = encoded,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                status = if (unchanged) existing.status else "DRAFT",
                generation = existing?.generation ?: 0,
                parentIds = existing?.parentIds ?: ""
            )
        )
    }

    suspend fun delete(id: String) {
        approvalDao?.revoke(id, System.currentTimeMillis())
        dao.deleteById(id)
    }
}
