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
        val existing = dao.findById(flow.id)
        val previousFlow = existing?.let { record ->
            runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull()
        }
        val preservedFlow = previousFlow?.let {
            WorkflowSaveMetadataPreserver.preserveOneShotTimestamps(flow, it)
        } ?: flow
        val encoded = AutomationFlowCodec.encode(preservedFlow)
        // Preserve approval only for a byte-identical saved definition. Any edit
        // resets the status to DRAFT, so the old approval cannot authorize it.
        val unchanged = existing?.steps == encoded && existing.name == preservedFlow.name.take(80)
        if (existing != null && !unchanged) {
            approvalDao?.revoke(flow.id, System.currentTimeMillis())
        }
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = preservedFlow.name.take(80),
                steps = encoded,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                status = if (unchanged) existing.status else "DRAFT",
                generation = existing?.generation ?: 0,
                parentIds = existing?.parentIds ?: ""
            )
        )
    }

    /**
     * Import is non-destructive: an ID collision creates a separate draft instead of
     * replacing a user's existing workflow or invalidating its approval silently.
     */
    suspend fun saveImportedFlow(flow: AutomationFlow): AutomationFlow {
        var imported = flow
        if (dao.findById(flow.id) != null) {
            var candidateId = WorkflowImportIdPolicy.resolve(flow.id, UUID.randomUUID().toString())
            while (dao.findById(candidateId) != null) {
                candidateId = WorkflowImportIdPolicy.resolve(flow.id, UUID.randomUUID().toString())
            }
            imported = flow.copy(id = candidateId)
        }
        saveFlow(imported)
        return imported
    }

    suspend fun delete(id: String) {
        approvalDao?.revoke(id, System.currentTimeMillis())
        dao.deleteById(id)
    }
}
