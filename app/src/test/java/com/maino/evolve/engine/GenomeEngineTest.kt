package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GenomeEngineTest {
 @Test fun mutationCreatesChildGeneration() {
  val parent = Genome(genes = listOf(AutomationGene(operation = "CHECK")))
  val child = GenomeEngine().mutate(parent, Random(1))
  assertEquals(parent.generation + 1, child.generation)
  assertEquals(listOf(parent.id), child.parentIds)
 }
 @Test fun crossoverTracksBothParents() {
  val first = Genome(genes = listOf(AutomationGene(operation = "A")))
  val second = Genome(genes = listOf(AutomationGene(operation = "B")))
  val child = GenomeEngine().crossover(first, second)
  assertEquals(2, child.parentIds.size)
  assertTrue(child.genes.isNotEmpty())
 }
}
