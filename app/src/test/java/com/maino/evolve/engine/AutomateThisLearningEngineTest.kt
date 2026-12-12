package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class AutomateThisLearningEngineTest {
    @Test fun combinesSequenceAndRecurrenceEvidenceWithoutExecutingAnything() {
        val day = 24L * 60L * 60L * 1000L
        val events = listOf(
            event("1", "SCREEN_ON", 1_000_000L),
            event("2", "SCREEN_OFF", 1_001_000L),
            event("3", "SCREEN_ON", 1_000_000L + day),
            event("4", "SCREEN_OFF", 1_001_000L + day),
            event("5", "SCREEN_ON", 1_000_000L + 2 * day),
            event("6", "SCREEN_OFF", 1_001_000L + 2 * day),
            event("invalid", "", 0L)
        )

        val report = AutomateThisLearningEngine().analyse(events)

        assertEquals(6, report.analysedEventCount)
        assertEquals(1, report.sequences.size)
        assertEquals("SCREEN_ON", report.sequences.single().firstEventType)
        assertEquals("SCREEN_OFF", report.sequences.single().secondEventType)
        assertEquals(3, report.taskSessions.size)
        assertEquals(3, report.activityHypotheses.size)
        assertTrue(report.activityHypotheses.all { it.activityClass == "SCREEN_INTERACTION" })
        assertTrue(report.activityHypotheses.none { it.userPurposeKnown })
        assertEquals(1, report.recurringTaskPatterns.size)
        assertEquals(3, report.recurringTaskPatterns.single().sessionCount)
        assertFalse(report.recurringTaskPatterns.single().userPurposeKnown)
        assertTrue(report.taskSessions.all { it.events.size == 2 })
        assertEquals(2, report.recurrencePredictions.size)
        assertTrue(report.recurrencePredictions.any { it.eventType == "SCREEN_ON" })
        assertTrue(report.recurrencePredictions.any { it.eventType == "SCREEN_OFF" })
        assertEquals(1, report.draftOpportunities.size)
        assertEquals("SCREEN_OFF", report.draftOpportunities.single().trigger)
        assertFalse(report.draftOpportunities.single().steps.any {
            it.startsWith("EXTERNAL:") || it == "TAP" || it == "TYPE"
        })
    }

    @Test fun rejectsInvalidSequenceConfiguration() {
        try {
            AutomateThisLearningEngine().analyse(emptyList(), minimumSequenceOccurrences = 1)
            fail("Expected invalid sequence threshold to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun event(id: String, type: String, timestamp: Long) =
        DeviceEvent(id, type, "test", timestamp, "fixture")

    @Test fun rejectsAnalysisInputAboveTheBoundedHistorySize() {
        val events = (1..(AutomateThisLearningEngine.MAX_ANALYSIS_EVENTS + 1)).map {
            event("event-$it", "SCREEN_ON", it.toLong())
        }
        assertTrue(runCatching { AutomateThisLearningEngine().analyse(events) }.isFailure)
    }

    @Test fun rejectsInvalidAnalysisTuningBeforeProcessing() {
        val engine = AutomateThisLearningEngine()
        assertTrue(runCatching { engine.analyse(emptyList(), maximumSequenceGapMillis = 0L) }.isFailure)
        assertTrue(runCatching { engine.analyse(emptyList(), minimumRecurrenceObservations = 2) }.isFailure)
    }
}
