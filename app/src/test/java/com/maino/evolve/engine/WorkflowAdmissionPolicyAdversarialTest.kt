package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Table-driven denial and exact-boundary coverage for the workflow admission gate. */
class WorkflowAdmissionPolicyAdversarialTest {
    private fun approvedRequest() = WorkflowAdmissionRequest(
        workflowId = "workflow-1",
        lifecycleStatus = "APPROVED",
        manualInvocation = false,
        triggerEnabled = true,
        triggerMatched = true,
        nowMillis = 10_000L,
        nextEligibleAtMillis = 10_000L,
        activeExecutionCount = 0,
        maximumConcurrentExecutions = 1,
        requiresExternalCapability = false,
        externalCapabilityGranted = false,
        userApprovalCurrent = true
    )

    @Test
    fun rejectsEveryInvalidIdentityClockAndConcurrencyBoundary() {
        val invalid = listOf(
            approvedRequest().copy(workflowId = ""),
            approvedRequest().copy(nowMillis = 0L),
            approvedRequest().copy(nextEligibleAtMillis = -1L),
            approvedRequest().copy(activeExecutionCount = -1),
            approvedRequest().copy(maximumConcurrentExecutions = 0)
        )

        invalid.forEachIndexed { index, request ->
            val decision = WorkflowAdmissionPolicy.evaluate(request)
            assertFalse("Invalid request $index must be denied.", decision.admitted)
            assertEquals(WorkflowAdmissionDecision.Code.INVALID_REQUEST, decision.code)
        }
    }

    @Test
    fun requiresApprovalEvenForManualRunsAndNeverRunsArchivedWorkflows() {
        val missingApproval = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(manualInvocation = true, userApprovalCurrent = false)
        )
        assertFalse(missingApproval.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.APPROVAL_REQUIRED, missingApproval.code)

        val archivedManual = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(lifecycleStatus = "ARCHIVED", manualInvocation = true)
        )
        assertFalse(archivedManual.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.NOT_APPROVED, archivedManual.code)
    }

    @Test
    fun automaticRunsRequireApprovedLifecycleEnabledTriggerAndMatch() {
        val cases = listOf(
            approvedRequest().copy(lifecycleStatus = "DRAFT") to WorkflowAdmissionDecision.Code.NOT_APPROVED,
            approvedRequest().copy(triggerEnabled = false) to WorkflowAdmissionDecision.Code.TRIGGER_DISABLED,
            approvedRequest().copy(triggerMatched = false) to WorkflowAdmissionDecision.Code.TRIGGER_NOT_MATCHED
        )

        cases.forEach { (request, expected) ->
            val decision = WorkflowAdmissionPolicy.evaluate(request)
            assertFalse(decision.admitted)
            assertEquals(expected, decision.code)
        }
    }

    @Test
    fun cooldownAndConcurrencyBoundariesAreFailClosed() {
        val beforeCooldown = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(nowMillis = 9_999L, nextEligibleAtMillis = 10_000L)
        )
        assertFalse(beforeCooldown.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.NOT_YET_ELIGIBLE, beforeCooldown.code)

        val atCooldown = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(nowMillis = 10_000L, nextEligibleAtMillis = 10_000L)
        )
        assertTrue(atCooldown.admitted)

        val atConcurrencyLimit = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(activeExecutionCount = 1, maximumConcurrentExecutions = 1)
        )
        assertFalse(atConcurrencyLimit.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.CONCURRENCY_LIMIT, atConcurrencyLimit.code)
    }

    @Test
    fun externalCapabilitiesMustBeExplicitlyGranted() {
        val denied = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(requiresExternalCapability = true, externalCapabilityGranted = false)
        )
        assertFalse(denied.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.CAPABILITY_UNAVAILABLE, denied.code)

        val granted = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(requiresExternalCapability = true, externalCapabilityGranted = true)
        )
        assertTrue(granted.admitted)
        assertEquals(WorkflowAdmissionDecision.Code.ADMITTED, granted.code)
    }

    @Test
    fun manualInvocationBypassesTriggerChecksButNotApprovalCooldownOrConcurrency() {
        val validManual = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(
                manualInvocation = true,
                triggerEnabled = false,
                triggerMatched = false
            )
        )
        assertTrue(validManual.admitted)

        val blockedByCooldown = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(manualInvocation = true, nowMillis = 5_000L, nextEligibleAtMillis = 6_000L)
        )
        assertEquals(WorkflowAdmissionDecision.Code.NOT_YET_ELIGIBLE, blockedByCooldown.code)

        val blockedByConcurrency = WorkflowAdmissionPolicy.evaluate(
            approvedRequest().copy(manualInvocation = true, activeExecutionCount = 1)
        )
        assertEquals(WorkflowAdmissionDecision.Code.CONCURRENCY_LIMIT, blockedByConcurrency.code)
    }

    @Test
    fun approvalAndCapabilityFlagsCannotBeSmuggledThroughOtherRequestFields() {
        val combinations = listOf(
            approvedRequest().copy(userApprovalCurrent = false, externalCapabilityGranted = true),
            approvedRequest().copy(userApprovalCurrent = false, triggerMatched = true),
            approvedRequest().copy(requiresExternalCapability = true, externalCapabilityGranted = false, manualInvocation = true)
        )

        combinations.forEach { request ->
            val decision = WorkflowAdmissionPolicy.evaluate(request)
            assertFalse("A missing approval or required capability must never be admitted.", decision.admitted)
        }
    }
}
