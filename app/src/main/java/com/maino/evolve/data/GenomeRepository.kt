package com.maino.evolve.data

import com.maino.evolve.engine.AutomationGene
import com.maino.evolve.engine.EvolutionEngine
import com.maino.evolve.engine.Genome
import com.maino.evolve.engine.WorkflowGenomeAdapter
import kotlinx.coroutines.flow.Flow

class GenomeRepository(
    private val dao: GenomeDao,
    private val evolutionEngine: EvolutionEngine = EvolutionEngine(),
    private val workflowAdapter: WorkflowGenomeAdapter = WorkflowGenomeAdapter()
) {
    fun observeRecent(): Flow<List<GenomeRecord>> = dao.observeRecent()

    suspend fun evolveFromDrafts(drafts: List<WorkflowRecord>, targetPopulation: Int = 6): List<GenomeRecord> {
        require(targetPopulation in 1..50)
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
        val draftPopulation = drafts.mapNotNull { workflowAdapter.adapt(it) }.map { candidate ->
            Genome(
                id = candidate.id,
                genes = candidate.steps.map { operation -> AutomationGene(operation = operation) },
                parentIds = emptyList(),
                generation = 0
            )
        }
        val seedPopulation = (previousPopulation + draftPopulation).distinctBy { it.id }
        if (seedPopulation.isEmpty()) return emptyList()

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
