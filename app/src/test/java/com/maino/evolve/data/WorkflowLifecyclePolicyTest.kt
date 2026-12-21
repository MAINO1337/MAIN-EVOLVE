package com.maino.evolve.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowLifecyclePolicyTest {
    @Test fun draftMustBeReviewedBeforeApproval() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED))
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.APPROVED))
    }

    @Test fun reviewedProposalCanBeApprovedButCannotReturnToDraft() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.APPROVED))
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.DRAFT))
    }

    @Test fun activeLifecycleStatesCanBeArchived() {
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.DRAFT, WorkflowStatus.ARCHIVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.REVIEWED, WorkflowStatus.ARCHIVED))
        assertTrue(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.APPROVED, WorkflowStatus.ARCHIVED))
    }

    @Test fun archivedAndUnknownStatesAreTerminal() {
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.ARCHIVED, WorkflowStatus.DRAFT))
        assertFalse(WorkflowLifecyclePolicy.canTransition(WorkflowStatus.ARCHIVED, WorkflowStatus.REVIEWED))
        assertFalse(WorkflowLifecyclePolicy.canTransition("UNKNOWN", WorkflowStatus.APPROVED))
    }
}
