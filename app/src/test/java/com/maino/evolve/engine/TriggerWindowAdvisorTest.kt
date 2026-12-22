package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerWindowAdvisorTest {
    private val advisor = TriggerWindowAdvisor()

    @Test fun createsBoundedWindowFromObservedDeviation() {
        val result = advisor.estimate(
            listOf(RecurrencePrediction("SCREEN_ON", 5, 3_600_000L, 10_000_000L, 0.8, 0.1))
        ).single()

        assertEquals(9_640_000L, result.earliestAtMillis)
        assertEquals(10_360_000L, result.latestAtMillis)
        assertEquals(TriggerWindowEstimate.ConfidenceBand.HIGH, result.confidenceBand)
        assertEquals(5, result.observations)
    }

    @Test fun enforcesMinimumToleranceAndPreventsNegativeWindowStart() {
        val result = advisor.estimate(
            listOf(RecurrencePrediction("POWER_CONNECTED", 3, 60_000L, 30_000L, 0.5, 0.0))
        ).single()

        assertEquals(1L, result.earliestAtMillis)
        assertEquals(90_000L, result.latestAtMillis)
        assertEquals(TriggerWindowEstimate.ConfidenceBand.MODERATE, result.confidenceBand)
    }

    @Test fun rejectsMalformedPredictionsAndSortsByConfidence() {
        val result = advisor.estimate(
            listOf(
                RecurrencePrediction("LOW", 3, 60_000L, 5_000L, 0.2, 0.0),
                RecurrencePrediction("HIGH", 4, 60_000L, 4_000L, 0.9, 0.0),
                RecurrencePrediction("", 4, 60_000L, 4_000L, 0.9, 0.0),
                RecurrencePrediction("BAD", 2, 60_000L, 4_000L, 0.9, 0.0)
            )
        )

        assertEquals(listOf("HIGH", "LOW"), result.map { it.eventType })
        assertEquals(TriggerWindowEstimate.ConfidenceBand.LOW, result.last().confidenceBand)
    }

    @Test fun capsToleranceAndHandlesTimestampOverflow() {
        val result = advisor.estimate(
            listOf(
                RecurrencePrediction(
                    "NETWORK_AVAILABLE", 8, 1_000_000L, Long.MAX_VALUE - 10L, 0.8, 1.0
                )
            )
        ).single()

        assertTrue(result.latestAtMillis == Long.MAX_VALUE)
        assertTrue(result.latestAtMillis - result.expectedAtMillis <= 250_000L)
    }
}
