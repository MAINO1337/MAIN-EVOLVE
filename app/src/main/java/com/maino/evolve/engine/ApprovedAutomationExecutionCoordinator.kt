package com.maino.evolve.engine

import com.maino.evolve.automation.ApprovedFlowInterpreter
import com.maino.evolve.automation.RuntimeDeviceSnapshot
import com.maino.evolve.automation.RuntimeExecutionResult
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.WorkflowApprovalDao
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.data.WorkflowDao
import com.maino.evolve.data.WorkflowExecutionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class AutomationDispatchResult(
    val workflowId: String,
    val eventId: String,
    val triggerNodeId: String,
    val status: String,
    val execution: RuntimeExecutionResult? = null,
    val reason: String? = null
)

/** Runs only the bounded safe subset after persisted approval and scope checks. */
class ApprovedAutomationExecutionCoordinator(
    private val workflowDao: WorkflowDao,
    private val approvalDao: WorkflowApprovalDao,
    private val approvalRepository: WorkflowApprovalRepository,
    private val executionRepository: WorkflowExecutionRepository,
    private val capabilityGranted: suspend (Set<String>) -> Boolean = { it.isEmpty() },
    private val snapshotForEvent: suspend (DeviceEvent) -> RuntimeDeviceSnapshot = { RuntimeDeviceSnapshot() },
    private val onLocalLog: suspend (String, String) -> Unit = { _, _ -> },
    private val router: ApprovedAutomationEventRouter = ApprovedAutomationEventRouter(
        workflowDao, approvalDao, approvalRepository
    ),
    private val approvalEngine: WorkflowApprovalEngine = WorkflowApprovalEngine(),
    private val interpreterFactory: (suspend (String) -> Unit) -> ApprovedFlowInterpreter =
        { logger -> ApprovedFlowInterpreter(onLocalLog = logger) }
) {
    suspend fun dispatch(event: DeviceEvent): List<AutomationDispatchResult> {
        val matches = router.route(event).take(MAX_MATCHES_PER_EVENT)
        val results = mutableListOf<AutomationDispatchResult>()
        for (match in matches) {
            val workflowId = match.workflowId
            if (!approvalRepository.isApprovedAndCurrent(workflowId)) {
                results += result(match, "BLOCKED", reason = "Approval is no longer current.")
                continue
            }
            val workflow = workflowDao.findById(workflowId)
            val approval = approvalDao.find(workflowId)
            if (workflow == null || approval == null || approval.status != "ACTIVE" || workflow.status != "APPROVED") {
                results += result(match, "BLOCKED", reason = "Workflow or active approval is unavailable.")
                continue
            }
            val flow = runCatching { AutomationFlowCodec.decode(workflow.steps).copy(id = workflowId) }.getOrNull()
            if (flow == null) {
                results += result(match, "BLOCKED", reason = "Workflow could not be decoded safely.")
                continue
            }
            val receipt = WorkflowApprovalReceipt(
                flowId = approval.workflowId,
                scopeFingerprint = approval.scopeFingerprint,
                approvedAt = approval.approvedAt,
                approvedCapabilities = approval.approvedCapabilities.split(',')
                    .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            )
            if (!approvalEngine.isCurrent(flow, receipt)) {
                results += result(match, "BLOCKED", reason = "Approval fingerprint no longer matches.")
                continue
            }
            if (!capabilityGranted(receipt.approvedCapabilities)) {
                results += result(match, "BLOCKED", reason = "A required Android capability is unavailable.")
                continue
            }

            val executionId = executionRepository.claim(workflowId, event.id, match.triggerNodeId)
            if (executionId == null) {
                results += result(match, "DUPLICATE", reason = "This event was already claimed for this trigger.")
                continue
            }
            if (!executionRepository.markRunning(executionId)) {
                results += result(match, "BLOCKED", reason = "Execution claim could not transition to RUNNING.")
                continue
            }

            try {
                if (!approvalRepository.isApprovedAndCurrent(workflowId)) {
                    executionRepository.fail(executionId, "Approval revoked before execution.")
                    results += result(match, "BLOCKED", reason = "Approval was revoked before execution.")
                    continue
                }
                val execution = interpreterFactory { message -> onLocalLog(workflowId, message) }
                    .execute(flow, match.triggerNodeId, receipt, snapshotForEvent(event))
                if (execution.completed) {
                    executionRepository.complete(executionId, execution.trace.joinToString("\n"))
                    results += result(match, "COMPLETED", execution)
                } else {
                    executionRepository.fail(executionId, execution.blockedReason ?: "Runtime blocked.")
                    results += result(match, "BLOCKED", execution, execution.blockedReason)
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    executionRepository.fail(executionId, "Execution cancelled.")
                }
                throw cancelled
            } catch (failure: Exception) {
                executionRepository.fail(executionId, failure.message ?: "Unexpected runtime failure.")
                results += result(match, "FAILED", reason = failure.message ?: "Unexpected runtime failure.")
            }
        }
        return results
    }

    private fun result(
        match: TriggerMatch,
        status: String,
        execution: RuntimeExecutionResult? = null,
        reason: String? = null
    ) = AutomationDispatchResult(
        workflowId = match.workflowId,
        eventId = match.eventId,
        triggerNodeId = match.triggerNodeId,
        status = status,
        execution = execution,
        reason = reason
    )

    companion object {
        const val MAX_MATCHES_PER_EVENT = 25
    }
}
