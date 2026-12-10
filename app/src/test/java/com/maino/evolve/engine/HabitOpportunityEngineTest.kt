package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class HabitOpportunityEngineTest {
    private fun habit(
        event: String = "NETWORK_AVAILABLE",
        confidence: Double = 0.7,
        samples: Int = 4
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
        recurrenceDescription = "About 1 hours between observations"
    )

    @Test fun proposesReviewOnlyWorkflowForSupportedHabit() {
        val proposal = HabitOpportunityEngine().propose(listOf(habit())).single()
        assertEquals("NETWORK_AVAILABLE", proposal.triggerEventType)
        assertEquals(10_801_000L, proposal.estimatedNextOccurrence)
        assertEquals("TRIGGER:NETWORK_AVAILABLE", proposal.reviewOnlySteps.first())
        assertEquals("END", proposal.reviewOnlySteps.last())
        assertFalse(proposal.reviewOnlySteps.any { it.startsWith("EXTERNAL:") })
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
