package com.maino.evolve.engine

import java.util.UUID
import kotlin.random.Random

data class AutomationGene(val id: String = UUID.randomUUID().toString(), val operation: String, val parameter: String = "")
data class Genome(val id: String = UUID.randomUUID().toString(), val genes: List<AutomationGene>, val parentIds: List<String> = emptyList(), val generation: Int = 0)

class GenomeEngine {
 fun mutate(parent: Genome, random: Random = Random.Default): Genome {
  if (parent.genes.isEmpty()) return parent.copy(id = UUID.randomUUID().toString(), generation = parent.generation + 1, parentIds = listOf(parent.id))
  val changed = parent.genes.toMutableList()
  val index = random.nextInt(changed.size)
  val gene = changed[index]
  changed[index] = gene.copy(parameter = if (gene.parameter.isBlank()) "variant-1" else gene.parameter + "-alt")
  return Genome(genes = changed, parentIds = listOf(parent.id), generation = parent.generation + 1)
 }
 fun crossover(first: Genome, second: Genome): Genome {
  val combined = (first.genes.take((first.genes.size + 1) / 2) + second.genes.drop(second.genes.size / 2)).distinctBy { it.operation }.take(12)
  return Genome(genes = combined, parentIds = listOf(first.id, second.id), generation = maxOf(first.generation, second.generation) + 1)
 }
}
