package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.engine.WorkflowApprovalEngine
import com.maino.evolve.engine.WorkflowApprovalReceipt
import kotlinx.coroutines.flow.Flow

class WorkflowApprovalRepository(
    private val workflowDao: WorkflowDao,
    private val approvalDao: WorkflowApprovalDao,
    private val approvalEngine: WorkflowApprovalEngine = WorkflowApprovalEngine()
) {
    fun observeActiveApprovals(): Flow<List<WorkflowApprovalRecord>> = approvalDao.observeActive()

    suspend fun approve(workflowId: String, userConfirmed: Boolean): Result<WorkflowApprovalRecord> {
        val record = workflowDao.findById(workflowId)
            ?: return Result.failure(IllegalArgumentException("Workflow does not exist."))
        val flow = runCatching { AutomationFlowCodec.decode(record.steps).copy(id = workflowId) }.getOrElse {
            return Result.failure(IllegalArgumentException("Workflow could not be decoded safely.", it))
        }
        val receipt = approvalEngine.approve(flow, userConfirmed).getOrElse {
            return Result.failure(it)
        }
        val stored = WorkflowApprovalRecord(
            workflowId = receipt.flowId,
            scopeFingerprint = receipt.scopeFingerprint,
            approvedAt = receipt.approvedAt,
            approvedCapabilities = receipt.approvedCapabilities.sorted().joinToString(","),
            status = "ACTIVE"
        )
        approvalDao.upsert(stored)
        workflowDao.updateStatus(workflowId, "APPROVED")
        return Result.success(stored)
    }

    suspend fun isApprovedAndCurrent(workflowId: String): Boolean {
        val record = workflowDao.findById(workflowId) ?: return false
        val approval = approvalDao.find(workflowId) ?: return false
        if (approval.status != "ACTIVE" || record.status != "APPROVED") return false
        val flow = runCatching { AutomationFlowCodec.decode(record.steps).copy(id = workflowId) }.getOrNull() ?: return false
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
        val revoked = approvalDao.revoke(workflowId, System.currentTimeMillis()) > 0
        if (revoked) workflowDao.updateStatus(workflowId, "REVOKED")
        return revoked
    }

    suspend fun deleteApproval(workflowId: String) = approvalDao.delete(workflowId)
}
