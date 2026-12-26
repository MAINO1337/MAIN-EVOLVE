package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.engine.OpportunityDraftValidator
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class WorkflowRepository(
    private val dao: WorkflowDao,
    private val draftValidator: OpportunityDraftValidator = OpportunityDraftValidator()
) {
    fun observeWorkflows(): Flow<List<WorkflowRecord>> = dao.observeAll()

    suspend fun getById(id: String): WorkflowRecord? = dao.getById(id)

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
                updatedAt = now
            )
        )
    }

    suspend fun saveInferredDraft(name: String, steps: List<String>, userPurpose: String): Result<String> {
        val purpose = userPurpose.trim()
        if (purpose.isBlank() || purpose.length > 500) return Result.failure(IllegalArgumentException("Explain the task purpose in 1–500 characters."))
        val validation = draftValidator.validate(name, steps.joinToString("\n"))
        if (!validation.isValid) return Result.failure(IllegalArgumentException(validation.findings.joinToString(" ")))
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        dao.upsert(
            WorkflowRecord(
                id = id,
                name = name.trim(),
                steps = validation.normalizedSteps.joinToString("\n"),
                createdAt = now,
                status = WorkflowStatus.DRAFT,
                origin = WorkflowOrigin.INFERRED,
                updatedAt = now,
                userPurpose = purpose
            )
        )
        return Result.success(id)
    }

    suspend fun updateInferredDraft(id: String, name: String, steps: List<String>, userPurpose: String): Result<Unit> {
        val purpose = userPurpose.trim()
        if (purpose.isBlank() || purpose.length > 500) return Result.failure(IllegalArgumentException("Explain the task purpose in 1–500 characters."))
        val validation = draftValidator.validate(name, steps.joinToString("\n"))
        if (!validation.isValid) return Result.failure(IllegalArgumentException(validation.findings.joinToString(" ")))
        val updated = dao.updateInferredDraft(
            id, name.trim(), validation.normalizedSteps.joinToString("\n"), purpose, System.currentTimeMillis()
        )
        return if (updated == 1) Result.success(Unit)
        else Result.failure(IllegalStateException("This inferred draft is no longer editable. Refresh and review its current status."))
    }

    suspend fun transitionStatus(id: String, targetStatus: String): Result<Unit> {
        val current = dao.getById(id)
            ?: return Result.failure(IllegalArgumentException("Workflow no longer exists."))
        if (current.origin != WorkflowOrigin.INFERRED) {
            return Result.failure(IllegalStateException("Lifecycle review actions are reserved for inferred proposals."))
        }
        if (!WorkflowLifecyclePolicy.canTransition(current.status, targetStatus)) {
            return Result.failure(IllegalStateException("Invalid workflow transition: ${current.status} → $targetStatus"))
        }
        if (targetStatus == WorkflowStatus.REVIEWED || targetStatus == WorkflowStatus.APPROVED) {
            if (current.userPurpose.isBlank()) return Result.failure(IllegalStateException("Confirm the task purpose before reviewing or approving this proposal."))
            if (current.origin == WorkflowOrigin.INFERRED) {
                val validation = draftValidator.validate(current.name, current.steps)
                if (!validation.isValid) return Result.failure(IllegalArgumentException(validation.findings.joinToString(" ")))
            }
        }
        val changed = dao.transitionStatus(id, current.status, targetStatus, System.currentTimeMillis())
        return if (changed == 1) Result.success(Unit)
        else Result.failure(IllegalStateException("Workflow changed during review. Refresh before trying again."))
    }

    suspend fun saveFlow(flow: AutomationFlow) {
        val now = System.currentTimeMillis()
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = flow.name.take(80),
                steps = AutomationFlowCodec.encode(flow),
                createdAt = now,
                updatedAt = now,
                status = WorkflowStatus.DRAFT,
                origin = WorkflowOrigin.IMPORTED
            )
        )
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}
