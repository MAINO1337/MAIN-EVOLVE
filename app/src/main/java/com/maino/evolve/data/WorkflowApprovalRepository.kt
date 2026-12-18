package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.engine.WorkflowApprovalEngine
import com.maino.evolve.engine.WorkflowApprovalReceipt
import kotlinx.coroutines.flow.Flow

/** Persists explicit user approval and revalidates it against the latest workflow graph. */
class WorkflowApprovalRepository(
    private val workflowDao: WorkflowDao,
    private val approvalDao: WorkflowApprovalDao,
    private val approvalEngine: WorkflowApprovalEngine = WorkflowApprovalEngine()
) {
    fun observeActiveApprovals(): Flow<List<WorkflowApprovalRecord>> = approvalDao.observeActive()

    suspend fun approve(workflowId: String, userConfirmed: Boolean): Result<WorkflowApprovalRecord> {
        if (!userConfirmed) return Result.failure(IllegalStateException("Explicit user confirmation is required."))
        val record = workflowDao.findById(workflowId)
            ?: return Result.failure(IllegalArgumentException("Workflow does not exist."))
        val flow = runCatching { AutomationFlowCodec.decode(record.steps).copy(id = workflowId) }
            .getOrElse { return Result.failure(IllegalArgumentException("Workflow could not be decoded safely.", it)) }
        val receipt = approvalEngine.approve(flow, userConfirmed).getOrElse { return Result.failure(it) }
        val stored = WorkflowApprovalRecord(
            workflowId = receipt.flowId,
            scopeFingerprint = receipt.scopeFingerprint,
            approvedAt = receipt.approvedAt,
            approvedCapabilities = receipt.approvedCapabilities.sorted().joinToString(","),
            status = WorkflowApprovalRecord.STATUS_ACTIVE
        )

        // Persist the receipt, then compare-and-set the workflow status against the
        // exact snapshot that was validated. A concurrent edit/deletion must fail closed.
        approvalDao.upsert(stored)
        if (workflowDao.approveIfUnchanged(workflowId, record.name, record.steps) != 1) {
            approvalDao.delete(workflowId)
            return Result.failure(IllegalStateException(
                "Workflow changed or disappeared while approval was being saved. Review it and approve again."
            ))
        }
        return Result.success(stored)
    }

    suspend fun isApprovedAndCurrent(workflowId: String): Boolean {
        val workflow = workflowDao.findById(workflowId) ?: return false
        val approval = approvalDao.find(workflowId) ?: return false
        if (approval.status != WorkflowApprovalRecord.STATUS_ACTIVE || workflow.status != "APPROVED") return false
        val flow = runCatching { AutomationFlowCodec.decode(workflow.steps).copy(id = workflowId) }.getOrNull()
            ?: return false
        val receipt = WorkflowApprovalReceipt(
            flowId = approval.workflowId,
            scopeFingerprint = approval.scopeFingerprint,
            approvedAt = approval.approvedAt,
            approvedCapabilities = approval.approvedCapabilities.split(',')
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
        return approvalEngine.isCurrent(flow, receipt)
    }

    suspend fun revoke(workflowId: String): Boolean {
        val changed = approvalDao.revoke(workflowId, System.currentTimeMillis()) > 0
        if (changed) workflowDao.updateStatus(workflowId, "REVOKED")
        return changed
    }
}
