package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import org.junit.Assert.*
import org.junit.Test

class HabitOpportunityEngineTest {
    private fun habit(
        event: String = "NETWORK_AVAILABLE",
        confidence: Double = 0.7,
        samples: Int = 4,
        packageName: String = ""
    ) = HabitHypothesis(
        id = "habit-1",
        eventType = event,
        source = "ConnectivityManager",
        sampleCount = samples,
        firstObservedAt = 1_000L,
        lastObservedAt = 7_201_000L,
        medianIntervalMillis = 3_600_000L,
        intervalVariation = 0.05,
        confidence = confidence,
        purposeHypothesis = "Possible network routine; intent unknown.",
        recurrenceDescription = "About 1 hours between observations",
        contextPackage = packageName
    )

    @Test fun proposesReviewOnlyWorkflowForSupportedHabit() {
        val proposal = HabitOpportunityEngine().propose(listOf(habit())).single()
        assertEquals("NETWORK_AVAILABLE", proposal.triggerEventType)
        assertEquals(10_801_000L, proposal.estimatedNextOccurrence)
        assertEquals(AutomationBlockType.TRIGGER, proposal.suggestedFlow.nodes.first().type)
        assertEquals(AutomationBlockType.LOG_EVENT, proposal.suggestedFlow.nodes[1].type)
        assertEquals(AutomationBlockType.END, proposal.suggestedFlow.nodes.last().type)
        assertTrue(proposal.suggestedFlow.constraints.any { it.contains("Not executable") })
    }

    @Test fun appOpeningProposalIsBoundToObservedPackage() {
        val proposal = HabitOpportunityEngine().propose(
            listOf(habit(event = "APP_FOREGROUND", packageName = "com.example.app"))
        ).single()
        val trigger = proposal.suggestedFlow.nodes.first()
        assertEquals(AutomationBlockType.APP_FOREGROUND, trigger.type)
        assertEquals("com.example.app", trigger.config["packageName"])
    }

    @Test fun rejectsAppOpeningWithoutObservedPackage() {
        assertTrue(HabitOpportunityEngine().propose(listOf(habit(event = "APP_FOREGROUND"))).isEmpty())
    }

    @Test fun rejectsLowConfidenceAndInsufficientSamples() {
        assertTrue(HabitOpportunityEngine().propose(listOf(habit(confidence = 0.2))).isEmpty())
        assertTrue(HabitOpportunityEngine().propose(listOf(habit(samples = 2))).isEmpty())
    }

    @Test fun rejectsUnsupportedEventTypes() {
        assertTrue(HabitOpportunityEngine().propose(listOf(habit(event = "APP_OPEN"))).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun confidenceThresholdMustBeBounded() {
        HabitOpportunityEngine().propose(emptyList(), minimumConfidence = 1.1)
    }
}
