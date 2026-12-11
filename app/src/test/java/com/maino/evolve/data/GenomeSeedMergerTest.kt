package com.maino.evolve.data

import com.maino.evolve.engine.AutomationGene
import com.maino.evolve.engine.Genome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenomeSeedMergerTest {
    @Test fun addsNewDraftsWhenPriorPopulationExists() {
        val previous = listOf(Genome(id = "old", genes = listOf(
            AutomationGene(operation = "TRIGGER:SCREEN_ON"),
            AutomationGene(operation = "END")
        )))
        val drafts = listOf(WorkflowRecord(
            id = "new", name = "New flow",
            steps = "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND",
            createdAt = 10L
        ))
        val merged = mergeGenomeSeeds(previous, drafts)
        assertEquals(listOf("old", "new"), merged.map { it.id })
    }

    @Test fun doesNotDuplicateExistingIds() {
        val previous = listOf(Genome(id = "same", genes = listOf(AutomationGene(operation = "END"))))
        val drafts = listOf(WorkflowRecord("same", "Duplicate", "TRIGGER:SCREEN_ON\nEND", 10L))
        assertEquals(1, mergeGenomeSeeds(previous, drafts).size)
    }

    @Test fun doesNotFlattenNativeGraphJsonIntoGenes() {
        val drafts = listOf(WorkflowRecord("graph", "Native graph", "{\\"version\\":1}", 10L))
        assertTrue(mergeGenomeSeeds(emptyList(), drafts).isEmpty())
    }
}
