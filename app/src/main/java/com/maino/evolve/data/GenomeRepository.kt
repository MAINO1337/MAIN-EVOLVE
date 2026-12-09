package com.maino.evolve.data

import com.maino.evolve.engine.AutomationGene
import com.maino.evolve.engine.EvolutionEngine
import com.maino.evolve.engine.Genome
import kotlinx.coroutines.flow.Flow

class GenomeRepository(
    private val dao: GenomeDao,
    private val evolutionEngine: EvolutionEngine = EvolutionEngine()
) {
    fun observeRecent(): Flow<List<GenomeRecord>> = dao.observeRecent()

    suspend fun evolveFromDrafts(drafts: List<WorkflowRecord>, targetPopulation: Int = 6): List<GenomeRecord> {
        val previousPopulation = dao.getRecent().map { record ->
            Genome(
                id = record.id,
                genes = record.genes.lines().filter { it.isNotBlank() }.map { line ->
                    val parts = line.split("\t", limit = 2)
                    AutomationGene(operation = parts[0], parameter = parts.getOrElse(1) { "" })
                },
                parentIds = record.parentIds.split(",").filter { it.isNotBlank() },
                generation = record.generation
            )
        }
        val seedPopulation = if (previousPopulation.isNotEmpty()) previousPopulation else drafts.map { draft ->
            Genome(
                id = draft.id,
                genes = draft.steps.lines().filter { it.isNotBlank() }
                    .map { AutomationGene(operation = it.trim()) },
                parentIds = draft.parentIds.split(",").filter { it.isNotBlank() },
                generation = draft.generation
            )
        }
        val evolved = evolutionEngine.evolve(seedPopulation, targetPopulation)
        val records = evolved.map { genome ->
            val evaluation = evolutionEngine.evaluate(genome)
            GenomeRecord(
                id = genome.id,
                genes = genome.genes.joinToString("\n") { it.operation + "\t" + it.parameter },
                parentIds = genome.parentIds.joinToString(","),
                generation = genome.generation,
                fitness = evaluation.fitness,
                createdAt = System.currentTimeMillis()
            )
        }
        records.forEach { dao.upsert(it) }
        return records
    }
}
