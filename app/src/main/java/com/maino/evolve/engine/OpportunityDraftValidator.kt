package com.maino.evolve.engine

data class OpportunityDraftValidation(
    val isValid: Boolean,
    val findings: List<String>,
    val normalizedSteps: List<String>
)

/** Validates edited proposals before persistence; it never grants execution permission. */
class OpportunityDraftValidator(
    private val safetyGate: WorkflowSafetyGate = WorkflowSafetyGate()
) {
    fun validate(name: String, stepsText: String): OpportunityDraftValidation {
        val lines = stepsText.trim().lines().map(String::trim)
        val findings = buildList {
            if (name.trim().isEmpty()) add("Give the draft a name.")
            if (name.trim().length > MAXIMUM_NAME_LENGTH) add("Draft name must be $MAXIMUM_NAME_LENGTH characters or fewer.")
            if (stepsText.isBlank()) add("Add a trigger and at least one operation.")
            if (lines.size < MINIMUM_STEPS || lines.size > OpportunityReviewEngine.MAXIMUM_STEPS) {
                add("A draft must contain between $MINIMUM_STEPS and ${OpportunityReviewEngine.MAXIMUM_STEPS} steps.")
            }
            if (lines.any { it.isBlank() }) add("Blank steps are not allowed.")
            if (lines.any { it.length > OpportunityReviewEngine.MAXIMUM_STEP_LENGTH }) {
                add("Each step must be ${OpportunityReviewEngine.MAXIMUM_STEP_LENGTH} characters or fewer.")
            }
            if (lines.firstOrNull()?.startsWith("TRIGGER:") != true) add("The first step must be a supported TRIGGER.")
            if (lines.lastOrNull() != "END") add("The final step must be END.")
            lines.forEachIndexed { index, step ->
                val decision = safetyGate.evaluate(step)
                if (!decision.allowedInSandbox) add("Step ${index + 1}: ${decision.reason}")
                if (decision.requiresUserApproval) add("Step ${index + 1} requires user approval and cannot be stored as an inferred safe draft.")
            }
        }.distinct()
        return OpportunityDraftValidation(findings.isEmpty(), findings, lines)
    }

    companion object {
        const val MINIMUM_STEPS = 3
        const val MAXIMUM_NAME_LENGTH = 80
    }
}
