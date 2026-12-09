package com.maino.evolve.engine

import kotlin.random.Random

data class GenomeEvaluation(
    val genome: Genome,
    val valid: Boolean,
    val fitness: Double,
    val reason: String
)

/** Selects and breeds only structurally complete, sandbox-allow-listed genomes. */
class EvolutionEngine(
    private val safetyGate: WorkflowSafetyGate = WorkflowSafetyGate(),
    private val genomeEngine: GenomeEngine = GenomeEngine()
) {
    private val workflowValidator = ExperimentEngine(safetyGate)

    fun evaluate(genome: Genome): GenomeEvaluation {
        val operations = genome.genes.map { it.operation.trim() }
        val candidate = WorkflowCandidate(genome.id, "Genome ${genome.id}", operations, 0)
        val validation = workflowValidator.evaluate(listOf(candidate)).single()
        val redundancyPenalty = (operations.size - operations.distinct().size) * 0.05
        val complexityPenalty = (operations.size - 4).coerceAtLeast(0) * 0.03
        val fitness = if (validation.valid) (1.0 - redundancyPenalty - complexityPenalty).coerceIn(0.0, 1.0) else 0.0
        return GenomeEvaluation(genome, validation.valid, fitness, validation.explanation)
    }

    fun evolve(population: List<Genome>, targetSize: Int = 6, random: Random = Random.Default): List<Genome> {
        require(targetSize in 1..50)
        val ranked = population.map(::evaluate).filter { it.valid }.sortedByDescending { it.fitness }
        if (ranked.isEmpty()) return emptyList()

        val first = ranked[0].genome
        val second = ranked.getOrNull(1)?.genome ?: first
        val nextGeneration = mutableListOf(
            first.copy(
                id = java.util.UUID.randomUUID().toString(),
                parentIds = listOf(first.id),
                generation = first.generation + 1
            )
        )

        while (nextGeneration.size < targetSize) {
            val proposed = if (nextGeneration.size % 2 == 0) {
                genomeEngine.crossover(first, second)
            } else {
                genomeEngine.mutate(first, random)
            }
            // Crossover can produce an invalid ordering/combination; fall back to a safe mutation.
            val child = if (evaluate(proposed).valid) proposed else genomeEngine.mutate(first, random)
            nextGeneration += child
        }
        return nextGeneration.take(targetSize)
    }
}
