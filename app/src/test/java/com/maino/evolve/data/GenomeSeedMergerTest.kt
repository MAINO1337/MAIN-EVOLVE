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
        val drafts = listOf(WorkflowRecord("graph", "Native graph", """{"version":1}""", 10L))
        assertTrue(mergeGenomeSeeds(emptyList(), drafts).isEmpty())
    }

    @Test fun inferredProposalsRequireExplicitApprovalBeforeEvolution() {
        val drafts = listOf(
            WorkflowRecord("inferred-draft", "Draft", "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND", 10L,
                origin = WorkflowOrigin.INFERRED),
            WorkflowRecord("inferred-reviewed", "Reviewed", "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND", 11L,
                status = WorkflowStatus.REVIEWED, origin = WorkflowOrigin.INFERRED),
            WorkflowRecord("inferred-approved", "Approved", "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND", 12L,
                status = WorkflowStatus.APPROVED, origin = WorkflowOrigin.INFERRED)
        )
        assertEquals(listOf("inferred-approved"), mergeGenomeSeeds(emptyList(), drafts).map { it.id })
    }

    @Test fun archivedManualWorkflowsAreNeverEvolutionSeeds() {
        val archived = WorkflowRecord(
            "archived", "Archived", "TRIGGER:SCREEN_ON\nEND", 10L,
            status = WorkflowStatus.ARCHIVED, origin = WorkflowOrigin.MANUAL
        )
        assertTrue(mergeGenomeSeeds(emptyList(), listOf(archived)).isEmpty())
    }
}
