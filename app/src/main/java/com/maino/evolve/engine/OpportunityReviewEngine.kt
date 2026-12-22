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
 * opportunity is offered as a user-reviewable draft. READY never means execute.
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
        val explicitCapture = opportunity.sourceSequence == "EXPLICIT_CAPTURE" && opportunity.uiActions.isNotEmpty()
        val confidenceValid = opportunity.confidence.isFinite() && opportunity.confidence in 0.0..1.0
        val minimumValidOccurrences = if (explicitCapture) 1 else 2
        val occurrencesValid = opportunity.observedOccurrences >= minimumValidOccurrences
        val triggerValid = opportunity.trigger.isNotBlank() &&
            opportunity.steps.firstOrNull() == "TRIGGER:${opportunity.trigger}"
        val stepsValid = opportunity.steps.isNotEmpty() && opportunity.steps.size <= MAXIMUM_STEPS &&
            opportunity.steps.all { it.isNotBlank() && it.length <= MAXIMUM_STEP_LENGTH }
        val capturedActionsValid = !explicitCapture || (
            opportunity.uiActions.size in 1..MAX_CAPTURED_UI_ACTIONS &&
                opportunity.uiActions.all { action ->
                    action.packageName.matches(PACKAGE_PATTERN) &&
                        action.resourceId.isNotBlank() && action.resourceId.length <= MAXIMUM_STEP_LENGTH &&
                        (action.type != UiDraftActionType.SCROLL || action.direction?.let { it in VALID_SCROLL_DIRECTIONS } == true)
                }
            )
        val evaluatedSteps = if (explicitCapture) {
            opportunity.steps.filterNot { it.startsWith("UI_TAP_NODE:") || it.startsWith("UI_SCROLL:") }
        } else {
            opportunity.steps
        }
        val safety = if (stepsValid) evaluatedSteps.map(safetyGate::evaluate) else emptyList()
        val hardBlockedSteps = safety.filter { !it.allowedInSandbox && !it.requiresUserApproval }
        val requiresApproval = safety.any { it.requiresUserApproval }
        val findings = buildList {
            if (!confidenceValid) add("Confidence is missing or outside the valid 0–1 range.")
            if (!occurrencesValid) add("The proposal has no trustworthy occurrence count.")
            if (!triggerValid) add("The first step must match the inferred event trigger.")
            if (!stepsValid) add("The proposal has an empty or oversized step list.")
            if (!capturedActionsValid) add("Captured UI selectors or directions are malformed.")
            hardBlockedSteps.forEach { add(it.reason) }
            if (requiresApproval || explicitCapture) {
                add("Device-side UI actions require a separate workflow approval before execution.")
            }
        }
        val blocked = !confidenceValid || !occurrencesValid || !triggerValid || !stepsValid ||
            !capturedActionsValid || hardBlockedSteps.isNotEmpty() || (requiresApproval && !explicitCapture)
        val enoughEvidence = if (explicitCapture) {
            opportunity.observedOccurrences >= 1 && confidenceValid && opportunity.confidence >= MINIMUM_CAPTURE_CONFIDENCE
        } else {
            opportunity.observedOccurrences >= minimumOccurrences && confidenceValid &&
                opportunity.confidence >= minimumConfidence
        }
        val status = when {
            blocked -> OpportunityReviewStatus.BLOCKED
            enoughEvidence -> OpportunityReviewStatus.READY_FOR_REVIEW
            else -> OpportunityReviewStatus.NEEDS_MORE_EVIDENCE
        }
        val explanation = when (status) {
            OpportunityReviewStatus.READY_FOR_REVIEW -> if (explicitCapture) {
                "One explicit capture is sufficient to create a review draft. Inspect every UI selector and approve the saved workflow separately; nothing will run now."
            } else {
                "Evidence and sandbox checks passed. This proposal can be saved as a draft for your review; nothing will run."
            }
            OpportunityReviewStatus.NEEDS_MORE_EVIDENCE ->
                "The inferred proposal needs at least $minimumOccurrences observations and ${(minimumConfidence * 100).toInt()}% confidence before draft admission."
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
        const val MAX_CAPTURED_UI_ACTIONS = 12
        const val MINIMUM_CAPTURE_CONFIDENCE = 0.45
        private val PACKAGE_PATTERN = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
        private val VALID_SCROLL_DIRECTIONS = setOf("UP", "DOWN", "LEFT", "RIGHT")
        const val MAXIMUM_STEP_LENGTH = 256
    }
}
