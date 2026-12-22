package com.maino.evolve.data

import androidx.room.withTransaction
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.engine.WorkflowApprovalEngine
import com.maino.evolve.engine.WorkflowApprovalReceipt
import kotlinx.coroutines.flow.Flow

/** Persists explicit user approval and revalidates it against the latest workflow graph. */
class WorkflowApprovalRepository(
    private val database: EvolveDatabase,
    private val approvalEngine: WorkflowApprovalEngine = WorkflowApprovalEngine()
) {
    private val workflowDao get() = database.workflowDao()
    private val approvalDao get() = database.workflowApprovalDao()

    fun observeActiveApprovals(): Flow<List<WorkflowApprovalRecord>> = approvalDao.observeActive()

    suspend fun approve(workflowId: String, userConfirmed: Boolean): Result<WorkflowApprovalRecord> {
        if (!userConfirmed) return Result.failure(IllegalStateException("Explicit user confirmation is required."))
        return database.withTransaction {
            val record = workflowDao.findById(workflowId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Workflow does not exist."))
            val inferredDraftCanBeReviewedAndApproved =
                record.origin == WorkflowOrigin.INFERRED &&
                    record.status == WorkflowStatus.DRAFT &&
                    WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED, record.origin) &&
                    WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.APPROVED, record.origin)
            val canApprove = WorkflowLifecyclePolicy.canTransition(
                record.status, WorkflowStatus.APPROVED, record.origin
            ) || inferredDraftCanBeReviewedAndApproved
            if (!canApprove) {
                return@withTransaction Result.failure(
                    IllegalStateException("Review this workflow before approving it.")
                )
            }
            if (record.origin == WorkflowOrigin.INFERRED && record.userPurpose.isBlank()) {
                return@withTransaction Result.failure(
                    IllegalStateException("Confirm the task purpose before approving this inferred workflow.")
                )
            }
            val flow = runCatching { AutomationFlowCodec.decode(record.steps).copy(id = workflowId) }
                .getOrElse {
                    return@withTransaction Result.failure(
                        IllegalArgumentException("Workflow could not be decoded safely.", it)
                    )
                }
            val receipt = approvalEngine.approve(flow, userConfirmed).getOrElse {
                return@withTransaction Result.failure(it)
            }
            val now = System.currentTimeMillis()
            val stored = WorkflowApprovalRecord(
                workflowId = receipt.flowId,
                scopeFingerprint = receipt.scopeFingerprint,
                approvedAt = now,
                approvedCapabilities = receipt.approvedCapabilities.sorted().joinToString(","),
                status = WorkflowApprovalRecord.STATUS_ACTIVE
            )

            // Receipt and workflow status commit atomically against the exact assessed snapshot.
            approvalDao.upsert(stored)
            if (workflowDao.approveIfUnchanged(workflowId, record.name, record.steps, now) != 1) {
                approvalDao.delete(workflowId)
                return@withTransaction Result.failure(IllegalStateException(
                    "Workflow changed or disappeared while approval was being saved. Review it and approve again."
                ))
            }
            Result.success(stored)
        }
    }

    suspend fun isApprovedAndCurrent(workflowId: String): Boolean = database.withTransaction {
        val workflow = workflowDao.findById(workflowId) ?: return@withTransaction false
        val approval = approvalDao.find(workflowId) ?: return@withTransaction false
        if (approval.status != WorkflowApprovalRecord.STATUS_ACTIVE || workflow.status != WorkflowStatus.APPROVED) {
            return@withTransaction false
        }
        val flow = runCatching { AutomationFlowCodec.decode(workflow.steps).copy(id = workflowId) }.getOrNull()
            ?: return@withTransaction false
        val receipt = WorkflowApprovalReceipt(
            flowId = approval.workflowId,
            scopeFingerprint = approval.scopeFingerprint,
            approvedAt = approval.approvedAt,
            approvedCapabilities = approval.approvedCapabilities.split(',')
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
        approvalEngine.isCurrent(flow, receipt)
    }

    suspend fun revoke(workflowId: String): Boolean = database.withTransaction {
        val now = System.currentTimeMillis()
        val changed = approvalDao.revoke(workflowId, now) > 0
        if (changed) workflowDao.updateStatus(workflowId, WorkflowStatus.REVOKED, now)
        changed
    }
}
