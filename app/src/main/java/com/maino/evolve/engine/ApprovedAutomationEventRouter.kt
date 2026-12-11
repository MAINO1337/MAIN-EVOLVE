package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.WorkflowApprovalDao
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.data.WorkflowDao

/** Rechecks exact approval scope before routing a newly observed event. No actions execute here. */
class ApprovedAutomationEventRouter(
    private val workflowDao: WorkflowDao,
    private val approvalDao: WorkflowApprovalDao,
    private val approvalRepository: WorkflowApprovalRepository,
    private val matcher: ApprovedTriggerMatcher = ApprovedTriggerMatcher()
) {
    suspend fun route(event: DeviceEvent): List<TriggerMatch> {
        val matches = mutableListOf<TriggerMatch>()
        for (approval in approvalDao.getActive()) {
            if (!approvalRepository.isApprovedAndCurrent(approval.workflowId)) continue
            val record = workflowDao.findById(approval.workflowId) ?: continue
            val flow = runCatching { AutomationFlowCodec.decode(record.steps).copy(id = approval.workflowId) }.getOrNull() ?: continue
            matches += matcher.match(flow, event)
        }
        return matches
    }
}
