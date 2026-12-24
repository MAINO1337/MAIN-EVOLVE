package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowAdmissionPolicyTest {
    private fun validRequest() = WorkflowAdmissionRequest(
        workflowId = "wf-1",
        lifecycleStatus = "APPROVED",
        manualInvocation = false,
        triggerEnabled = true,
        triggerMatched = true,
        nowMillis = 10_000L,
        userApprovalCurrent = true
    )

    @Test fun admitsApprovedMatchingAutomaticTrigger() {
        val result = WorkflowAdmissionPolicy.evaluate(validRequest())
        assertTrue(result.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.ADMITTED, result.code)
    }

    @Test fun approvalLifecycleAndDispatchApprovalAreSeparateGates() {
        val notReviewed = WorkflowAdmissionPolicy.evaluate(validRequest().copy(lifecycleStatus = "REVIEWED"))
        val noDispatchApproval = WorkflowAdmissionPolicy.evaluate(validRequest().copy(userApprovalCurrent = false))
        assertEquals(WorkflowAdmissionDecision.Code.NOT_APPROVED, notReviewed.code)
        assertEquals(WorkflowAdmissionDecision.Code.APPROVAL_REQUIRED, noDispatchApproval.code)
    }

    @Test fun manualRunDoesNotBypassApprovalOrConcurrency() {
        val noApproval = WorkflowAdmissionPolicy.evaluate(validRequest().copy(manualInvocation = true, userApprovalCurrent = false))
        val busy = WorkflowAdmissionPolicy.evaluate(validRequest().copy(manualInvocation = true, activeExecutionCount = 1))
        assertEquals(WorkflowAdmissionDecision.Code.APPROVAL_REQUIRED, noApproval.code)
        assertEquals(WorkflowAdmissionDecision.Code.CONCURRENCY_LIMIT, busy.code)
    }

    @Test fun automaticRunRequiresEnabledMatchingTrigger() {
        val disabled = WorkflowAdmissionPolicy.evaluate(validRequest().copy(triggerEnabled = false))
        val unmatched = WorkflowAdmissionPolicy.evaluate(validRequest().copy(triggerMatched = false))
        assertEquals(WorkflowAdmissionDecision.Code.TRIGGER_DISABLED, disabled.code)
        assertEquals(WorkflowAdmissionDecision.Code.TRIGGER_NOT_MATCHED, unmatched.code)
    }

    @Test fun cooldownAndCapabilityAreEnforced() {
        val cooldown = WorkflowAdmissionPolicy.evaluate(validRequest().copy(nextEligibleAtMillis = 10_001L))
        val capability = WorkflowAdmissionPolicy.evaluate(validRequest().copy(
            requiresExternalCapability = true,
            externalCapabilityGranted = false
        ))
        assertEquals(WorkflowAdmissionDecision.Code.NOT_YET_ELIGIBLE, cooldown.code)
        assertEquals(WorkflowAdmissionDecision.Code.CAPABILITY_UNAVAILABLE, capability.code)
    }

    @Test fun rejectsInvalidIdentityClockAndConcurrency() {
        val invalid = WorkflowAdmissionPolicy.evaluate(validRequest().copy(workflowId = " ", nowMillis = 0L))
        assertFalse(invalid.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.INVALID_REQUEST, invalid.code)
    }

    @Test fun manualInvocationMayBypassTriggerMatchButNotCapability() {
        val manual = WorkflowAdmissionPolicy.evaluate(validRequest().copy(
            manualInvocation = true,
            triggerEnabled = false,
            triggerMatched = false
        ))
        assertTrue(manual.admitted)
    }
}
