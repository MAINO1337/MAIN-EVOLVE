package com.maino.evolve.data

import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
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
        // Include new drafts even when a saved population already exists.
        val seedPopulation = mergeGenomeSeeds(previousPopulation, drafts)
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

    suspend fun saveFlow(flow: AutomationFlow) {
        dao.upsert(
            WorkflowRecord(
                id = flow.id,
                name = flow.name.take(80),
                steps = AutomationFlowCodec.encode(flow),
                createdAt = System.currentTimeMillis(),
                status = "DRAFT"
            )
        )
    }

    suspend fun delete(id: String) = dao.deleteById(id)
}

/** Native graph JSON is intentionally not flattened into a linear genome. */
internal fun mergeGenomeSeeds(
    previousPopulation: List<Genome>,
    drafts: List<WorkflowRecord>
): List<Genome> {
    val draftSeeds = drafts.mapNotNull { draft ->
        val lines = draft.steps.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        if (lines.isEmpty() || lines.first().startsWith("{")) return@mapNotNull null
        Genome(
            id = draft.id,
            genes = lines.map { AutomationGene(operation = it) },
            parentIds = draft.parentIds.split(",").filter(String::isNotBlank),
            generation = draft.generation
        )
    }
    return (previousPopulation + draftSeeds).distinctBy { it.id }
}
