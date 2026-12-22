package com.maino.evolve.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowLifecyclePolicyTest {
    @Test fun inferredDraftMustBeReviewedBeforeApproval() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED))
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.APPROVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.APPROVED))
    }

    @Test fun manualAndImportedDraftsCanBeExplicitlyApproved() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.APPROVED, WorkflowOrigin.MANUAL))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.APPROVED, WorkflowOrigin.IMPORTED))
    }

    @Test fun approvedAndReviewableStatesCanBeArchived() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.ARCHIVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.ARCHIVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.APPROVED, WorkflowStatus.ARCHIVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVOKED, WorkflowStatus.ARCHIVED))
    }

    @Test fun revocationAndArchiveTransitionsAreBounded() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.APPROVED, WorkflowStatus.REVOKED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVOKED, WorkflowStatus.DRAFT))
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.ARCHIVED, WorkflowStatus.REVIEWED))
        assertFalse(WorkflowLifecyclePolicy.canTransition("UNKNOWN", WorkflowStatus.APPROVED))
    }
}
