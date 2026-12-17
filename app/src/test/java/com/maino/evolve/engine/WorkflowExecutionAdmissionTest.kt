package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkflowExecutionAdmissionTest {
    @Test fun liveExecutionDisabledAlwaysBlocksEvenIfApprovalWasPreviouslyGranted() {
        assertEquals(
            "Live workflow execution is disabled until the approval and release gates are complete.",
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = false,
                explicitlyApproved = true
            )
        )
    }

    @Test fun enabledExecutionStillRequiresExplicitApproval() {
        assertEquals(
            "Workflow has not received explicit user approval.",
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = true,
                explicitlyApproved = false
            )
        )
    }

    @Test fun executionIsAdmittedOnlyWhenBothGatesAreSatisfied() {
        assertNull(
            WorkflowExecutionAdmission.denialReason(
                liveExecutionEnabled = true,
                explicitlyApproved = true
            )
        )
    }
}
