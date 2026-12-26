package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovedWorkflowDispatcherTest {
    private class RecordingJournal : WorkflowExecutionJournal {
        val events = mutableListOf<String>()
        override suspend fun begin(workflowId: String, workflowName: String, trigger: String): String {
            events += "begin:$workflowId:$trigger"
            return "journal-run-1"
        }
        override suspend fun finish(
            runId: String,
            state: WorkflowRunTerminalState,
            trace: List<String>,
            blockedReason: String?
        ) {
            events += "finish:$runId:$state"
        }
    }
    private fun request(now: Long = 10_000L) = WorkflowAdmissionRequest(
        workflowId = "approved-flow",
        lifecycleStatus = "APPROVED",
        manualInvocation = true,
        triggerEnabled = false,
        triggerMatched = false,
        nowMillis = now,
        userApprovalCurrent = true
    )

    private fun flow() = AutomationFlow(
        name = "Dispatch test",
        nodes = listOf(
            AutomationNode(id = "entry", type = AutomationBlockType.TRIGGER, config = mapOf("event" to "MANUAL")),
            AutomationNode(id = "end", type = AutomationBlockType.END)
        ),
        connections = listOf(AutomationConnection("entry", "NEXT", "end"))
    )

    private fun dispatcher() = ApprovedWorkflowDispatcher(
        AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
            RuntimeActionResult(true, "recorded")
        })
    )

    @Test fun explicitApprovalIsRequiredBeforeRuntimeStarts() = runBlocking {
        val result = dispatcher().dispatch(request().copy(userApprovalCurrent = false), flow(), "MANUAL")
        assertFalse(result.started)
        assertEquals(WorkflowAdmissionDecision.Code.APPROVAL_REQUIRED, result.admission.code)
        assertNull(result.execution)
    }

    @Test fun approvedManualDispatchExecutesValidatedFlow() = runBlocking {
        val result = dispatcher().dispatch(request(), flow(), "MANUAL")
        assertTrue(result.started)
        assertNotNull(result.execution)
        assertTrue(result.execution!!.completed)
    }

    @Test fun automaticDispatchRequiresEnabledMatchingTrigger() = runBlocking {
        val disabled = dispatcher().dispatch(request().copy(
            manualInvocation = false, triggerEnabled = false, triggerMatched = true
        ), flow(), "MANUAL")
        val unmatched = dispatcher().dispatch(request().copy(
            manualInvocation = false, triggerEnabled = true, triggerMatched = false
        ), flow(), "MANUAL")
        assertEquals(WorkflowAdmissionDecision.Code.TRIGGER_DISABLED, disabled.admission.code)
        assertEquals(WorkflowAdmissionDecision.Code.TRIGGER_NOT_MATCHED, unmatched.admission.code)
        assertNull(disabled.execution)
        assertNull(unmatched.execution)
    }

    @Test fun concurrencyAndCapabilityDenialsNeverStartRuntime() = runBlocking {
        val busy = dispatcher().dispatch(request().copy(activeExecutionCount = 1), flow(), "MANUAL")
        val noCapability = dispatcher().dispatch(request().copy(
            requiresExternalCapability = true, externalCapabilityGranted = false
        ), flow(), "MANUAL")
        assertEquals(WorkflowAdmissionDecision.Code.CONCURRENCY_LIMIT, busy.admission.code)
        assertEquals(WorkflowAdmissionDecision.Code.CAPABILITY_UNAVAILABLE, noCapability.admission.code)
        assertNull(busy.execution)
        assertNull(noCapability.execution)
    }

    @Test fun cooldownLoopGuardBlocksRepeatedAutomaticDispatch() = runBlocking {
        val d = dispatcher()
        val automatic = request().copy(manualInvocation = false, triggerEnabled = true, triggerMatched = true)
        val first = d.dispatch(automatic, flow(), "MANUAL", cooldownMillis = 5_000L)
        val second = d.dispatch(automatic.copy(nowMillis = 11_000L), flow(), "MANUAL", cooldownMillis = 5_000L)
        assertTrue(first.started)
        assertFalse(second.started)
        assertNotNull(second.throttleReason)
    }
    @Test fun concurrentDispatchesRespectInternalPerWorkflowReservation() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blockingFlow = AutomationFlow(
            name = "Concurrent dispatch test",
            nodes = listOf(
                AutomationNode(id = "entry", type = AutomationBlockType.TRIGGER, config = mapOf("event" to "MANUAL")),
                AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT),
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ),
            connections = listOf(
                AutomationConnection("entry", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
        val d = ApprovedWorkflowDispatcher(AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
            entered.complete(Unit)
            release.await()
            RuntimeActionResult(true, "released")
        }))
        val first = async { d.dispatch(request(), blockingFlow, "MANUAL") }
        entered.await()
        val second = d.dispatch(request(now = 10_001L), flow(), "MANUAL")
        assertFalse(second.started)
        assertTrue(second.throttleReason.orEmpty().contains("concurrent", ignoreCase = true))
        release.complete(Unit)
        assertTrue(first.await().started)
    }


    @Test fun explicitManualRunCanExecuteDraftButAutomaticDispatchCannot() = runBlocking {
        val manualDraft = dispatcher().dispatch(
            request().copy(lifecycleStatus = "DRAFT", manualInvocation = true),
            flow(),
            "MANUAL"
        )
        val automaticDraft = dispatcher().dispatch(
            request().copy(
                lifecycleStatus = "DRAFT",
                manualInvocation = false,
                triggerEnabled = true,
                triggerMatched = true
            ),
            flow(),
            "MANUAL"
        )
        assertTrue(manualDraft.started)
        assertEquals(WorkflowAdmissionDecision.Code.NOT_APPROVED, automaticDraft.admission.code)
        assertNull(automaticDraft.execution)
    }

    @Test fun dispatcherPersistsStartAndSuccessfulTerminalState() = runBlocking {
        val journal = RecordingJournal()
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = {
                AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
                    RuntimeActionResult(true, "recorded")
                })
            },
            journal = journal
        )
        val result = d.dispatch(request(), flow(), "MANUAL")
        assertTrue(result.started)
        assertEquals("journal-run-1", result.runId)
        assertEquals(
            listOf("begin:approved-flow:MANUAL", "finish:journal-run-1:COMPLETED"),
            journal.events
        )
    }

    @Test fun cancellationIsPersistedAsCancelledBeforeItPropagates() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val journal = RecordingJournal()
        // The test must reach the action dispatcher before cancelling. A trigger-to-end
        // flow never invokes the dispatcher and would leave entered.await() suspended.
        val cancellableFlow = AutomationFlow(
            name = "Cancellation dispatch test",
            nodes = listOf(
                AutomationNode(id = "entry", type = AutomationBlockType.TRIGGER, config = mapOf("event" to "MANUAL")),
                AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT),
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ),
            connections = listOf(
                AutomationConnection("entry", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = {
                AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
                    entered.complete(Unit)
                    awaitCancellation()
                })
            },
            journal = journal
        )
        val run = async { d.dispatch(request(), cancellableFlow, "MANUAL") }
        entered.await()
        run.cancelAndJoin()
        assertEquals(
            listOf("begin:approved-flow:MANUAL", "finish:journal-run-1:CANCELLED"),
            journal.events
        )
    }

    @Test fun archivedWorkflowCannotRunEvenWithManualConfirmation() = runBlocking {
        val result = dispatcher().dispatch(
            request().copy(lifecycleStatus = "ARCHIVED", manualInvocation = true),
            flow(),
            "MANUAL"
        )
        assertFalse(result.started)
        assertEquals(WorkflowAdmissionDecision.Code.NOT_APPROVED, result.admission.code)
        assertNull(result.execution)
    }

    @Test fun journalStartFailureFailsClosedBeforeRuntimeConstruction() = runBlocking {
        var runtimeConstructions = 0
        val failingJournal = object : WorkflowExecutionJournal {
            override suspend fun begin(workflowId: String, workflowName: String, trigger: String): String {
                throw IllegalStateException("database unavailable")
            }
            override suspend fun finish(
                runId: String,
                state: WorkflowRunTerminalState,
                trace: List<String>,
                blockedReason: String?
            ) = Unit
        }
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = {
                runtimeConstructions++
                AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
                    RuntimeActionResult(true, "unexpected")
                })
            },
            journal = failingJournal
        )

        val result = d.dispatch(request(), flow(), "MANUAL")

        assertFalse(result.started)
        assertNull(result.execution)
        assertEquals(0, runtimeConstructions)
        assertTrue(result.throttleReason.orEmpty().contains("history", ignoreCase = true))
    }

    @Test fun terminalJournalFailureIsReportedWithoutHidingCompletedExecution() = runBlocking {
        val failingTerminalJournal = object : WorkflowExecutionJournal {
            override suspend fun begin(workflowId: String, workflowName: String, trigger: String) = "run-terminal-failure"
            override suspend fun finish(
                runId: String,
                state: WorkflowRunTerminalState,
                trace: List<String>,
                blockedReason: String?
            ) {
                throw IllegalStateException("write failed")
            }
        }
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = {
                AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
                    RuntimeActionResult(true, "executed")
                })
            },
            journal = failingTerminalJournal
        )

        val result = d.dispatch(request(), flow(), "MANUAL")

        assertTrue(result.started)
        assertTrue(result.execution!!.completed)
        assertEquals("run-terminal-failure", result.runId)
        assertTrue(result.journalWarning.orEmpty().contains("terminal history update failed"))
    }

    @Test fun runtimeFailureIsPersistedAsBlocked() = runBlocking {
        val journal = RecordingJournal()
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = { throw IllegalStateException("runtime construction failed") },
            journal = journal
        )

        val result = d.dispatch(request(), flow(), "MANUAL")

        assertFalse(result.started)
        assertEquals(false, result.execution?.completed)
        assertEquals("runtime construction failed", result.execution?.blockedReason)
        assertEquals(
            listOf("begin:approved-flow:MANUAL", "finish:journal-run-1:BLOCKED"),
            journal.events
        )
    }


    @Test fun runtimeConstructionFailureDoesNotConsumeCooldownWindow() = runBlocking {
        var failFirstConstruction = true
        val automatic = request().copy(
            manualInvocation = false,
            triggerEnabled = true,
            triggerMatched = true
        )
        val d = ApprovedWorkflowDispatcher(
            runtimeProvider = {
                if (failFirstConstruction) {
                    failFirstConstruction = false
                    throw IllegalStateException("runtime provider unavailable")
                }
                AutomationFlowRuntime(AutomationRuntimeActionDispatcher { _, _ ->
                    RuntimeActionResult(true, "retry succeeded")
                })
            }
        )

        val failedStart = d.dispatch(automatic, flow(), "MANUAL", cooldownMillis = 30_000L)
        val retry = d.dispatch(automatic, flow(), "MANUAL", cooldownMillis = 30_000L)

        assertFalse(failedStart.started)
        assertTrue(failedStart.throttleReason.orEmpty().contains("could not start", ignoreCase = true))
        assertTrue(retry.started)
        assertTrue(retry.execution!!.completed)
    }

}
