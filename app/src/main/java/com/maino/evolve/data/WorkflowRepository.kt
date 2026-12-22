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
        val now = System.currentTimeMillis()
        dao.upsert(
            WorkflowRecord(
                id = UUID.randomUUID().toString(),
                name = name.trim().take(80),
                steps = steps.joinToString("\n"),
                createdAt = now,
                status = WorkflowStatus.DRAFT,
                origin = WorkflowOrigin.MANUAL,
                updatedAt = now
            )
        )
    }

    suspend fun saveFlow(flow: AutomationFlow) {
        val inferred = flow.sourceFormat == "MAINO_LEARNING_REVIEW"
        val imported = flow.sourceFormat.startsWith("AUTOMATE", ignoreCase = true) ||
            flow.sourceFormat.startsWith("MACRODROID", ignoreCase = true)
        val origin = when {
            inferred -> WorkflowOrigin.INFERRED
            imported -> WorkflowOrigin.IMPORTED
            else -> WorkflowOrigin.MANUAL
        }
        persistFlow(flow, origin)
    }

    private suspend fun persistFlow(flow: AutomationFlow, originForNew: String) {
        val existing = dao.findById(flow.id)
        val previousFlow = existing?.let { record ->
            runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull()
        }
        val preservedFlow = previousFlow?.let {
            WorkflowSaveMetadataPreserver.preserveOneShotTimestamps(flow, it)
        } ?: flow
        val encoded = AutomationFlowCodec.encode(preservedFlow)
        val unchanged = existing?.steps == encoded && existing.name == preservedFlow.name.take(80)
        val now = System.currentTimeMillis()
        if (existing != null && !unchanged) {
            approvalDao?.revoke(flow.id, now)
        }
        val inferredSource = preservedFlow.sourceFormat == "MAINO_LEARNING_REVIEW"
        val importedSource = preservedFlow.sourceFormat.startsWith("AUTOMATE", ignoreCase = true) ||
            preservedFlow.sourceFormat.startsWith("MACRODROID", ignoreCase = true)
        val origin = when {
            existing == null -> originForNew
            existing.origin == WorkflowOrigin.MANUAL && inferredSource -> WorkflowOrigin.INFERRED
            existing.origin == WorkflowOrigin.MANUAL && importedSource -> WorkflowOrigin.IMPORTED
            else -> existing.origin
        }
        val userPurpose = if (origin == WorkflowOrigin.INFERRED) {
            preservedFlow.variables["userPurpose"]?.trim()?.take(500)
                ?: existing?.userPurpose.orEmpty()
        } else {
            existing?.userPurpose.orEmpty()
        }
        val newStatus = when {
            unchanged -> existing.status
            origin == WorkflowOrigin.INFERRED && userPurpose.isNotBlank() -> WorkflowStatus.REVIEWED
            else -> WorkflowStatus.DRAFT
        }
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = preservedFlow.name.take(80),
                steps = encoded,
                createdAt = existing?.createdAt ?: now,
                status = newStatus,
                generation = existing?.generation ?: 0,
                parentIds = existing?.parentIds ?: "",
                origin = origin,
                updatedAt = now,
                reviewedAt = if (unchanged) existing.reviewedAt else if (newStatus == WorkflowStatus.REVIEWED) now else null,
                approvedAt = if (unchanged) existing.approvedAt else null,
                userPurpose = userPurpose
            )
        )
    }

    /** Import is non-destructive: an ID collision creates a separate draft. */
    suspend fun saveImportedFlow(flow: AutomationFlow): AutomationFlow {
        var imported = flow
        if (dao.findById(flow.id) != null) {
            var candidateId = WorkflowImportIdPolicy.resolve(flow.id, UUID.randomUUID().toString())
            while (dao.findById(candidateId) != null) {
                candidateId = WorkflowImportIdPolicy.resolve(flow.id, UUID.randomUUID().toString())
            }
            imported = flow.copy(id = candidateId)
        }
        persistFlow(imported, WorkflowOrigin.IMPORTED)
        return imported
    }

    suspend fun transitionStatus(id: String, targetStatus: String): Result<Unit> {
        val current = dao.findById(id)
            ?: return Result.failure(IllegalArgumentException("Workflow no longer exists."))
        if (current.origin != WorkflowOrigin.INFERRED) {
            return Result.failure(IllegalStateException("Lifecycle review transitions are reserved for inferred proposals."))
        }
        if (targetStatus == WorkflowStatus.APPROVED) {
            return Result.failure(IllegalStateException("Use explicit workflow approval to approve a proposal."))
        }
        if (!WorkflowLifecyclePolicy.canTransition(current.status, targetStatus, current.origin)) {
            return Result.failure(IllegalStateException("Invalid workflow transition: " + current.status + " → " + targetStatus))
        }
        if (targetStatus == WorkflowStatus.REVIEWED && current.userPurpose.isBlank()) {
            return Result.failure(IllegalStateException("Confirm the task purpose before marking this proposal reviewed."))
        }
        val changed = dao.transitionStatus(id, current.status, targetStatus, System.currentTimeMillis())
        return if (changed == 1) Result.success(Unit)
        else Result.failure(IllegalStateException("Workflow changed during review. Refresh and try again."))
    }

    suspend fun delete(id: String) {
        approvalDao?.revoke(id, System.currentTimeMillis())
        dao.deleteById(id)
    }
}
