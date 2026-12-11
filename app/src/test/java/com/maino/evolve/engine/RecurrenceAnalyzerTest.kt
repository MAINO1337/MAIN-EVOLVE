package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class RecurrenceAnalyzerTest {
    private fun event(id: String, type: String, timestamp: Long) =
        DeviceEvent(id, type, "test", timestamp, "fixture")

    @Test fun predictsNextTimestampFromStableDailyEvents() {
        val events = listOf(
            event("1", "POWER_CONNECTED", 1_000_000L),
            event("2", "POWER_CONNECTED", 1_000_000L + DAY),
            event("3", "POWER_CONNECTED", 1_000_000L + 2 * DAY)
        )
        val result = RecurrenceAnalyzer().analyze(events).single()
        assertEquals(3, result.observations)
        assertEquals(DAY, result.medianIntervalMillis)
        assertEquals(1_000_000L + 3 * DAY, result.nextExpectedTimestamp)
        assertTrue(result.confidence > 0.0)
        assertEquals(0.0, result.intervalDeviationRatio, 0.0)
    }

    @Test fun usesMedianAndReducesConfidenceForIrregularIntervals() {
        val events = listOf(
            event("1", "SCREEN_ON", 1_000_000L),
            event("2", "SCREEN_ON", 1_000_000L + DAY),
            event("3", "SCREEN_ON", 1_000_000L + 2 * DAY + DAY / 2),
            event("4", "SCREEN_ON", 1_000_000L + 3 * DAY)
        )
        val result = RecurrenceAnalyzer().analyze(events).single()
        assertEquals(DAY, result.medianIntervalMillis)
        assertTrue(result.intervalDeviationRatio > 0.0)
        assertTrue(result.confidence < 0.75)
    }

    @Test fun requiresThreeDistinctValidObservations() {
        val events = listOf(
            event("1", "NETWORK_AVAILABLE", 100_000L),
            event("2", "NETWORK_AVAILABLE", 100_000L),
            event("3", "NETWORK_AVAILABLE", 200_000L)
        )
        assertTrue(RecurrenceAnalyzer().analyze(events).isEmpty())
    }

    @Test fun ignoresEventsWithUnreasonableIntervals() {
        val events = listOf(
            event("1", "APP_OPEN", 1_000_000L),
            event("2", "APP_OPEN", 1_000_000L + 10L),
            event("3", "APP_OPEN", 1_000_000L + 20L)
        )
        assertTrue(RecurrenceAnalyzer().analyze(events).isEmpty())
    }

    @Test fun doesNotPredictFromStaleHistoryAfterLongGap() {
        val events = listOf(
            event("1", "APP_OPEN", 1_000_000L),
            event("2", "APP_OPEN", 1_000_000L + DAY),
            event("3", "APP_OPEN", 1_000_000L + 2 * DAY),
            event("4", "APP_OPEN", 1_000_000L + 200 * DAY)
        )
        assertTrue(RecurrenceAnalyzer().analyze(events).isEmpty())
    }

    @Test fun rejectsInvalidConfiguration() {
        try {
            RecurrenceAnalyzer().analyze(emptyList(), minimumObservations = 2)
            fail("Expected invalid minimum observations to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    companion object {
        private const val DAY = 24L * 60L * 60L * 1000L
    }
}
