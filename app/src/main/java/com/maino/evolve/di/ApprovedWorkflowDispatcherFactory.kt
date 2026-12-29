package com.maino.evolve.di

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.WorkflowRunJournal
import com.maino.evolve.data.WorkflowRunRecord
import com.maino.evolve.engine.ApprovedWorkflowDispatcher
import com.maino.evolve.engine.AutomationFlowRuntime
import com.maino.evolve.engine.AutomationRuntimeActionDispatcher
import com.maino.evolve.engine.RuntimeActionResult
import com.maino.evolve.engine.WorkflowExecutionJournal
import com.maino.evolve.engine.WorkflowRunTerminalState

internal fun createApprovedWorkflowDispatcher(
    eventRepository: EventRepository,
    runJournal: WorkflowRunJournal
): ApprovedWorkflowDispatcher = ApprovedWorkflowDispatcher(
    runtimeProvider = { flow ->
        AutomationFlowRuntime(
            actionDispatcher = AutomationRuntimeActionDispatcher { node, _ ->
                if (node.type == AutomationBlockType.LOG_EVENT) {
                    val message = (node.config["message"] ?: node.title).take(500)
                    eventRepository.record(
                        type = "WORKFLOW_RUNTIME_LOG",
                        source = "AUTOMATION_STUDIO",
                        summary = message,
                        attributes = flow.id
                    )
                    RuntimeActionResult(true, "Local event saved to history.")
                } else {
                    RuntimeActionResult(
                        false,
                        "No approved local provider handles ${node.type.name}; device and external actions are blocked."
                    )
                }
            }
        )
    },
    journal = object : WorkflowExecutionJournal {
        override suspend fun begin(workflowId: String, workflowName: String, trigger: String): String =
            runJournal.begin(workflowId, workflowName, trigger)

        override suspend fun finish(
            runId: String,
            state: WorkflowRunTerminalState,
            trace: List<String>,
            blockedReason: String?
        ) {
            runJournal.finish(
                id = runId,
                state = when (state) {
                    WorkflowRunTerminalState.COMPLETED -> WorkflowRunRecord.COMPLETED
                    WorkflowRunTerminalState.BLOCKED -> WorkflowRunRecord.BLOCKED
                    WorkflowRunTerminalState.CANCELLED -> WorkflowRunRecord.CANCELLED
                },
                trace = trace,
                blockedReason = blockedReason
            )
        }
    }
)
