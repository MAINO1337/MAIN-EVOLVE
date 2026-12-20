package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.learning.data.ApprovedProposalFlowFactory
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

    suspend fun saveFlow(flow: AutomationFlow) {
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

    /**
     * Idempotently stores an approved proposal as an editable, disabled workflow draft.
     * The deterministic flow ID prevents duplicate drafts when approval handling retries.
     */
    suspend fun createDraftFromApprovedProposal(proposal: LearningProposalEntity): AutomationFlow {
        val flow = ApprovedProposalFlowFactory.create(proposal)
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = flow.name.take(80),
                steps = AutomationFlowCodec.encode(flow),
                createdAt = proposal.createdAt,
                status = "DRAFT"
            )
        )
        return flow
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}
