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

    @Test fun explicitTaskCaptureUsesOnlyCapturedSignalsAndAllowsSingleSequence() {
        val events = listOf(
            event("before", "SCREEN_ON", 100L),
            event("start", "TASK_CAPTURE_STARTED", 200L),
            event("app-open", "APP_FOREGROUND", 300L),
            event("app-close", "APP_BACKGROUND", 400L),
            event("stop", "TASK_CAPTURE_STOPPED", 500L),
            event("after", "POWER_CONNECTED", 600L)
        )
        val report = AutomateThisLearningEngine().analyse(events)
        assertEquals(4, report.analysedEventCount)
        assertEquals(2, report.captureEventCount)
        assertEquals(200L, report.captureStartTimestamp)
        assertFalse(report.captureActive)
        assertTrue(report.captureCompleted)
        assertEquals(1, report.sequences.size)
        assertEquals(1, report.draftOpportunities.size)
    }

    @Test fun completedExplicitUiCaptureProducesEditableActionDraft() {
        val events = listOf(
            event("start", "TASK_CAPTURE_STARTED", 100L),
            DeviceEvent("tap1", "UI_NODE_CLICKED", "AutomateThisAccessibility", 200L, "click",
                "packageName=com.example.app;viewId=com.example.app:id/open;className=android.widget.Button"),
            DeviceEvent("tap2", "UI_NODE_CLICKED", "AutomateThisAccessibility", 300L, "click",
                "packageName=com.example.app;viewId=com.example.app:id/submit;className=android.widget.Button"),
            event("stop", "TASK_CAPTURE_STOPPED", 400L)
        )
        val report = AutomateThisLearningEngine().analyse(events)
        assertTrue(report.captureCompleted)
        assertEquals(1, report.draftOpportunities.size)
        assertEquals(2, report.draftOpportunities.single().uiActions.size)
        assertEquals("APP_FOREGROUND", report.draftOpportunities.single().trigger)
        assertTrue(report.triggerTimingSuggestions.none { it.eventType.startsWith("UI_") })
    }

    @Test fun explicitCaptureEventsAreExcludedAndCannotBridgeAutonomousSessions() {
        val events = listOf(
            event("before", "SCREEN_ON", 100L),
            event("start", "TASK_CAPTURE_STARTED", 200L),
            event("captured1", "APP_FOREGROUND", 300L),
            event("captured2", "APP_BACKGROUND", 400L),
            event("stop", "TASK_CAPTURE_STOPPED", 500L),
            event("after1", "SCREEN_OFF", 600L),
            event("after2", "SCREEN_ON", 700L),
            event("after3", "SCREEN_OFF", 800L)
        )

        val report = AutomateThisLearningEngine().analyse(events)

        assertEquals(4, report.analysedEventCount)
        assertEquals(2, report.captureEventCount)
        assertTrue(report.sequences.none {
            it.firstEventType == "SCREEN_ON" && it.secondEventType == "SCREEN_OFF"
        })
        assertTrue(report.taskSessions.all { session ->
            session.events.none { it.id == "captured1" || it.id == "captured2" }
        })
        assertEquals(1, report.draftOpportunities.count { it.trigger == "APP_FOREGROUND" })
    }

    @Test fun olderCompletedCapturesNeverEnterAutonomousHistory() {
        val events = listOf(
            event("start1", "TASK_CAPTURE_STARTED", 100L),
            event("old1", "APP_FOREGROUND", 200L),
            event("old2", "APP_BACKGROUND", 300L),
            event("stop1", "TASK_CAPTURE_STOPPED", 400L),
            event("history1", "SCREEN_ON", 500L),
            event("history2", "SCREEN_OFF", 600L),
            event("start2", "TASK_CAPTURE_STARTED", 700L),
            event("new1", "POWER_CONNECTED", 800L),
            event("new2", "POWER_DISCONNECTED", 900L),
            event("stop2", "TASK_CAPTURE_STOPPED", 1000L)
        )

        val report = AutomateThisLearningEngine().analyse(events)

        assertEquals(2, report.analysedEventCount)
        assertEquals(2, report.captureEventCount)
        assertTrue(report.taskSessions.none { session ->
            session.events.any { it.id == "old1" || it.id == "old2" || it.id == "new1" || it.id == "new2" }
        })
    }

    private fun event(id: String, type: String, timestamp: Long) =
        DeviceEvent(id, type, "test", timestamp, "fixture")
    @Test fun explicitCaptureDoesNotDisableBackgroundHabitLearning() {
        val events = listOf(
            event("screen1", "SCREEN_ON", 100L),
            event("screen2", "SCREEN_OFF", 200L),
            event("screen3", "SCREEN_ON", 300L),
            event("screen4", "SCREEN_OFF", 400L),
            event("start", "TASK_CAPTURE_STARTED", 500L),
            event("app-open", "APP_FOREGROUND", 600L),
            event("app-close", "APP_BACKGROUND", 700L),
            event("stop", "TASK_CAPTURE_STOPPED", 800L)
        )
        val report = AutomateThisLearningEngine().analyse(events)
        assertTrue(report.sequences.any { it.firstEventType == "SCREEN_ON" && it.secondEventType == "SCREEN_OFF" && it.occurrences == 2 })
        assertTrue(report.sequences.any { it.firstEventType == "APP_FOREGROUND" && it.secondEventType == "APP_BACKGROUND" && it.occurrences == 1 })
        assertTrue(report.draftOpportunities.any { it.trigger == "APP_FOREGROUND" })
        assertEquals(2, report.captureEventCount)
    }

}
