package com.maino.evolve.engine

data class WorkflowCandidate(val id: String, val name: String, val steps: List<String>, val estimatedCost: Int)
data class CandidateScore(val candidate: WorkflowCandidate, val valid: Boolean, val fitness: Double, val explanation: String)

/** Structural sandbox only: no Android actions are executed in v0.1. */
class ExperimentEngine {
 fun evaluate(candidates: List<WorkflowCandidate>): List<CandidateScore> = candidates.map { candidate ->
  val hasTrigger = candidate.steps.any { it.startsWith("TRIGGER:") }
  val hasEnd = candidate.steps.any { it == "END" }
  val bounded = candidate.steps.size in 2..12 && candidate.estimatedCost >= 0
  val valid = hasTrigger && hasEnd && bounded
  val score = if (valid) (1.0 - candidate.estimatedCost.coerceIn(0, 100) / 150.0).coerceIn(0.0, 1.0) else 0.0
  CandidateScore(candidate, valid, score, when { !hasTrigger -> "Rejected: missing trigger."; !hasEnd -> "Rejected: missing END termination."; !bounded -> "Rejected: workflow bounds or cost invalid."; else -> "Structurally valid; score reflects simulated cost only." })
 }.sortedByDescending { it.fitness }
}
