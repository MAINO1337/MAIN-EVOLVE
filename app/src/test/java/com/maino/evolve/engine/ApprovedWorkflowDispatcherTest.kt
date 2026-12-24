package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovedWorkflowDispatcherTest {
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

}
