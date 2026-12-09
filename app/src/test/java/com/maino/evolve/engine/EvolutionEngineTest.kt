package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EvolutionEngineTest {
    private val engine = EvolutionEngine()

    @Test fun evaluatesOnlyCompleteSafeGenomes() {
        val safe = Genome(genes = listOf(
            AutomationGene(operation = "TRIGGER:NETWORK_LOST"),
            AutomationGene(operation = "CHECK_NETWORK"),
            AutomationGene(operation = "END")
        ))
        val unsafe = Genome(genes = listOf(
            AutomationGene(operation = "TRIGGER:NETWORK_LOST"),
            AutomationGene(operation = "SEND_MESSAGE"),
            AutomationGene(operation = "END")
        ))
        assertTrue(engine.evaluate(safe).valid)
        assertFalse(engine.evaluate(unsafe).valid)
    }

    @Test fun evolvesFixedSizeSafeNextGeneration() {
        val seed = Genome(genes = listOf(
            AutomationGene(operation = "TRIGGER:POWER_CONNECTED"),
            AutomationGene(operation = "CHECK_BATTERY"),
            AutomationGene(operation = "RECORD_EVENT"),
            AutomationGene(operation = "END")
        ))
        val next = engine.evolve(listOf(seed), targetSize = 5, random = Random(7))
        assertEquals(5, next.size)
        assertTrue(next.all { engine.evaluate(it).valid })
        assertTrue(next.all { it.generation == seed.generation + 1 })
    }

    @Test fun refusesToBreedUnsafePopulation() {
        val unsafe = Genome(genes = listOf(
            AutomationGene(operation = "TRIGGER:NETWORK_LOST"),
            AutomationGene(operation = "RUN_SHELL"),
            AutomationGene(operation = "END")
        ))
        assertTrue(engine.evolve(listOf(unsafe)).isEmpty())
    }
}
