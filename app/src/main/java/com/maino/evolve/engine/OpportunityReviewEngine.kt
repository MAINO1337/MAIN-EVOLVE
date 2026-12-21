package com.maino.evolve.engine

enum class OpportunityReviewStatus {
    READY_FOR_REVIEW,
    NEEDS_MORE_EVIDENCE,
    BLOCKED
}

data class OpportunityReview(
    val opportunity: AutomationOpportunity,
    val status: OpportunityReviewStatus,
    val evidenceOccurrences: Int,
    val confidencePercent: Int,
    val safetyFindings: List<String>,
    val explanation: String
)

/**
 * Applies evidence-quality and sandbox-admission checks before an inferred
 * opportunity is offered as a user-reviewable draft.
 *
 * "Ready" means only that the proposal is sufficiently evidenced and safe
 * to save for explicit review. This class never schedules or executes it.
 */
class OpportunityReviewEngine(
    private val safetyGate: WorkflowSafetyGate = WorkflowSafetyGate(),
    private val minimumOccurrences: Int = DEFAULT_MINIMUM_OCCURRENCES,
    private val minimumConfidence: Double = DEFAULT_MINIMUM_CONFIDENCE
) {
    init {
        require(minimumOccurrences >= 2) { "minimumOccurrences must be at least two." }
        require(minimumConfidence in 0.0..1.0) { "minimumConfidence must be between zero and one." }
    }

    fun review(opportunity: AutomationOpportunity): OpportunityReview {
        val confidenceValid = opportunity.confidence.isFinite() && opportunity.confidence in 0.0..1.0
        val occurrencesValid = opportunity.observedOccurrences >= 2
        val triggerValid = opportunity.trigger.isNotBlank() &&
            opportunity.steps.firstOrNull() == "TRIGGER:${opportunity.trigger}"
        val stepsValid = opportunity.steps.isNotEmpty() && opportunity.steps.size <= MAXIMUM_STEPS &&
            opportunity.steps.all { it.isNotBlank() && it.length <= MAXIMUM_STEP_LENGTH }
        val safety = if (stepsValid) opportunity.steps.map(safetyGate::evaluate) else emptyList()
        val unsafeSteps = safety.filterNot { it.allowedInSandbox }
        val findings = buildList {
            if (!confidenceValid) add("Confidence is missing or outside the valid 0–1 range.")
            if (!occurrencesValid) add("The proposal has no trustworthy occurrence count.")
            if (!triggerValid) add("The first step must match the inferred event trigger.")
            if (!stepsValid) add("The proposal has an empty or oversized step list.")
            unsafeSteps.forEach { add(it.reason) }
            if (safety.any { it.requiresUserApproval }) add("A step requires approval and cannot be admitted as an inferred sandbox proposal.")
        }
        val blocked = !confidenceValid || !occurrencesValid || !triggerValid || !stepsValid ||
            unsafeSteps.isNotEmpty() || safety.any { it.requiresUserApproval }
        val enoughEvidence = opportunity.observedOccurrences >= minimumOccurrences &&
            confidenceValid && opportunity.confidence >= minimumConfidence
        val status = when {
            blocked -> OpportunityReviewStatus.BLOCKED
            enoughEvidence -> OpportunityReviewStatus.READY_FOR_REVIEW
            else -> OpportunityReviewStatus.NEEDS_MORE_EVIDENCE
        }
        val explanation = when (status) {
            OpportunityReviewStatus.READY_FOR_REVIEW ->
                "Evidence and sandbox checks passed. This proposal can be saved as a draft for your review; nothing will run."
            OpportunityReviewStatus.NEEDS_MORE_EVIDENCE ->
                "The proposal is structurally safe, but needs at least $minimumOccurrences observations and ${(minimumConfidence * 100).toInt()}% confidence before draft admission."
            OpportunityReviewStatus.BLOCKED -> findings.joinToString(" ")
        }
        return OpportunityReview(
            opportunity = opportunity,
            status = status,
            evidenceOccurrences = opportunity.observedOccurrences,
            confidencePercent = if (confidenceValid) (opportunity.confidence * 100).toInt() else 0,
            safetyFindings = findings,
            explanation = explanation
        )
    }

    fun reviewAll(opportunities: List<AutomationOpportunity>): List<OpportunityReview> =
        opportunities.map(::review).sortedWith(
            compareBy<OpportunityReview> { it.status.ordinal }
                .thenByDescending { it.confidencePercent }
                .thenByDescending { it.evidenceOccurrences }
                .thenBy { it.opportunity.name }
        )

    companion object {
        const val DEFAULT_MINIMUM_OCCURRENCES = 3
        const val DEFAULT_MINIMUM_CONFIDENCE = 0.50
        const val MAXIMUM_STEPS = 32
        const val MAXIMUM_STEP_LENGTH = 256
    }
}