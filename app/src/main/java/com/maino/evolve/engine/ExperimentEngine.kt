package com.maino.evolve.engine

data class WorkflowCandidate(val id: String, val name: String, val steps: List<String>, val estimatedCost: Int)
data class CandidateScore(val candidate: WorkflowCandidate, val valid: Boolean, val fitness: Double, val explanation: String)

/** Structural and allow-list validation only; this engine never executes Android actions. */
class ExperimentEngine(private val safetyGate: WorkflowSafetyGate = WorkflowSafetyGate()) {
    fun evaluate(candidates: List<WorkflowCandidate>): List<CandidateScore> = candidates.map { candidate ->
        val triggerCount = candidate.steps.count { it.startsWith("TRIGGER:") }
        val hasTrigger = triggerCount == 1 && candidate.steps.firstOrNull()?.startsWith("TRIGGER:") == true
        val hasEnd = candidate.steps.lastOrNull() == "END" && candidate.steps.count { it == "END" } == 1
        val bounded = candidate.steps.size in 2..12 && candidate.estimatedCost >= 0
        val unsafeStep = candidate.steps.firstOrNull { !safetyGate.evaluate(it).allowedInSandbox }
        val valid = hasTrigger && hasEnd && bounded && unsafeStep == null
        val explanation = when {
            !hasTrigger -> "Rejected: exactly one supported trigger must be the first step."
            !hasEnd -> "Rejected: exactly one END terminator must be the final step."
            !bounded -> "Rejected: workflow bounds or cost invalid."
            unsafeStep != null -> "Rejected: operation is blocked by the sandbox policy: $unsafeStep"
            else -> "Structurally valid and sandbox-allow-listed; score reflects simulated cost only."
        }
        val score = if (valid) {
            (1.0 - candidate.estimatedCost.coerceIn(0, 100) / 150.0).coerceIn(0.0, 1.0)
        } else 0.0
        CandidateScore(candidate, valid, score, explanation)
    }.sortedByDescending { it.fitness }
}
