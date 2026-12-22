package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpportunityReviewEngineTest {
    private val engine = OpportunityReviewEngine()

    private fun candidate(
        confidence: Double = 0.75,
        occurrences: Int = 4,
        steps: List<String> = listOf("TRIGGER:NETWORK_AVAILABLE", "CHECK_NETWORK", "RECORD_EVENT", "END"),
        trigger: String = "NETWORK_AVAILABLE"
    ) = AutomationOpportunity(
        name = "Network follow-up",
        trigger = trigger,
        steps = steps,
        rationale = "Repeated local event sequence.",
        confidence = confidence,
        observedOccurrences = occurrences,
        sourceSequence = "NETWORK_LOST -> NETWORK_AVAILABLE"
    )

    @Test fun admitsWellSupportedSandboxProposalForUserReviewOnly() {
        val result = engine.review(candidate())
        assertEquals(OpportunityReviewStatus.READY_FOR_REVIEW, result.status)
        assertEquals(4, result.evidenceOccurrences)
        assertTrue(result.explanation.contains("nothing will run"))
    }

    @Test fun requiresMinimumObservationsAndConfidence() {
        assertEquals(OpportunityReviewStatus.NEEDS_MORE_EVIDENCE, engine.review(candidate(occurrences = 2)).status)
        assertEquals(OpportunityReviewStatus.NEEDS_MORE_EVIDENCE, engine.review(candidate(confidence = 0.49)).status)
    }

    @Test fun blocksExternalSideEffectsAndApprovalRequiredSteps() {
        val result = engine.review(candidate(steps = listOf("TRIGGER:NETWORK_AVAILABLE", "SEND_MESSAGE", "END")))
        assertEquals(OpportunityReviewStatus.BLOCKED, result.status)
        assertFalse(result.safetyFindings.isEmpty())
    }

    @Test fun blocksTriggerMismatchAndMalformedConfidence() {
        assertEquals(OpportunityReviewStatus.BLOCKED, engine.review(candidate(trigger = "SCREEN_ON")).status)
        assertEquals(OpportunityReviewStatus.BLOCKED, engine.review(candidate(confidence = Double.NaN)).status)
    }

    @Test fun oneExplicitCaptureCanBecomeReviewDraftButStillRequiresWorkflowApproval() {
        val captured = AutomationOpportunity(
            name = "Captured UI task",
            trigger = "APP_FOREGROUND",
            steps = listOf("TRIGGER:APP_FOREGROUND", "UI_TAP_NODE:com.example:id/submit", "END"),
            rationale = "Explicit user capture.",
            confidence = 0.6,
            uiActions = listOf(
                UiActionDraft(UiDraftActionType.TAP, "com.example.app", "com.example.app:id/submit")
            ),
            observedOccurrences = 1,
            sourceSequence = "EXPLICIT_CAPTURE"
        )
        val result = engine.review(captured)
        assertEquals(OpportunityReviewStatus.READY_FOR_REVIEW, result.status)
        assertTrue(result.explanation.contains("approve the saved workflow separately"))
    }

    @Test fun reviewAllPrioritizesReadyProposalsDeterministically() {
        val low = candidate(confidence = 0.4, occurrences = 2).copy(name = "Needs evidence")
        val ready = candidate().copy(name = "Ready")
        val result = engine.reviewAll(listOf(low, ready))
        assertEquals(listOf("Ready", "Needs evidence"), result.map { it.opportunity.name })
    }
}
