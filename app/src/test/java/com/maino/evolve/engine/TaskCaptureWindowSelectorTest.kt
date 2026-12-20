package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskCaptureWindowSelectorTest {
    @Test fun selectsOnlyEventsInsideLatestCompletedCapture() {
        val events = listOf(
            event("before", "SCREEN_ON", 100L),
            event("start1", "TASK_CAPTURE_STARTED", 200L),
            event("first", "APP_FOREGROUND", 300L),
            event("stop1", "TASK_CAPTURE_STOPPED", 400L),
            event("between", "POWER_CONNECTED", 500L),
            event("start2", "TASK_CAPTURE_STARTED", 600L),
            event("second", "APP_FOREGROUND", 700L),
            event("third", "APP_BACKGROUND", 800L),
            event("stop2", "TASK_CAPTURE_STOPPED", 900L),
            event("after", "SCREEN_OFF", 1000L)
        )
        val capture = TaskCaptureWindowSelector.latest(events)!!
        assertEquals(600L, capture.startedAt)
        assertEquals(900L, capture.endedAt)
        assertFalse(capture.active)
        assertEquals(listOf("second", "third"), capture.events.map { it.id })
    }

    @Test fun reportsAnActiveCaptureWithoutIncludingStartMarker() {
        val capture = TaskCaptureWindowSelector.latest(listOf(
            event("start", "TASK_CAPTURE_STARTED", 100L),
            event("app", "APP_FOREGROUND", 200L)
        ))!!
        assertTrue(capture.active)
        assertNull(capture.endedAt)
        assertEquals(listOf("app"), capture.events.map { it.id })
    }

    @Test fun ordersCaptureMarkersAroundSameTimestampEventsDeterministically() {
        val capture = TaskCaptureWindowSelector.latest(listOf(
            event("stop", "TASK_CAPTURE_STOPPED", 500L),
            event("app", "APP_FOREGROUND", 500L),
            event("start", "TASK_CAPTURE_STARTED", 500L)
        ))!!
        assertEquals(500L, capture.startedAt)
        assertEquals(500L, capture.endedAt)
        assertFalse(capture.active)
        assertEquals(listOf("app"), capture.events.map { it.id })
    }

    @Test fun returnsAllCaptureWindowsAndKeepsTheirEvidenceSeparate() {
        val windows = TaskCaptureWindowSelector.all(listOf(
            event("start1", "TASK_CAPTURE_STARTED", 100L),
            event("first", "APP_FOREGROUND", 200L),
            event("stop1", "TASK_CAPTURE_STOPPED", 300L),
            event("start2", "TASK_CAPTURE_STARTED", 400L),
            event("second", "SCREEN_ON", 500L),
            event("stop2", "TASK_CAPTURE_STOPPED", 600L)
        ))
        assertEquals(2, windows.size)
        assertEquals(listOf("first"), windows[0].events.map { it.id })
        assertEquals(listOf("second"), windows[1].events.map { it.id })
        assertFalse(windows.any { it.active })
    }

    private fun event(id: String, type: String, timestamp: Long) =
        DeviceEvent(id, type, "test", timestamp, type)
}
