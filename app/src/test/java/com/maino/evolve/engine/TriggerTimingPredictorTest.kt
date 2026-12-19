package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerTimingPredictorTest {
    @Test fun suggestsRepeatedLocalHourWithoutClaimingAnExactSchedule() {
        val events = (0..2).map { day ->
            event("e$day", "APP_FOREGROUND", timestamp(day, 7))
        }
        val suggestion = TriggerTimingPredictor().suggest(events).single()
        assertEquals("APP_FOREGROUND", suggestion.eventType)
        assertEquals(3, suggestion.observations)
        assertTrue(suggestion.description.contains("07:00"))
        assertTrue(suggestion.confidence >= TriggerTimingPredictor.STABILITY_THRESHOLD)
    }

    @Test fun requiresAtLeastThreeObservationsAndStableTiming() {
        val two = listOf(
            event("a", "SCREEN_ON", timestamp(0, 7)),
            event("b", "SCREEN_ON", timestamp(1, 19))
        )
        assertTrue(TriggerTimingPredictor().suggest(two).isEmpty())
        val scattered = listOf(
            event("a", "SCREEN_ON", timestamp(0, 2)),
            event("b", "SCREEN_ON", timestamp(1, 10)),
            event("c", "SCREEN_ON", timestamp(2, 18)),
            event("d", "SCREEN_ON", timestamp(3, 5)),
            event("e", "SCREEN_ON", timestamp(4, 13))
        )
        assertTrue(TriggerTimingPredictor().suggest(scattered).isEmpty())
    }

    @Test fun doesNotCombineHourAndWeekdayModesWhenTheyDoNotCoincide() {
        fun localTime(day: Int, hour: Int): Long = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val events = listOf(
            event("m8", "SCREEN_ON", localTime(Calendar.MONDAY, 8)),
            event("m9", "SCREEN_ON", localTime(Calendar.MONDAY, 9)),
            event("m10", "SCREEN_ON", localTime(Calendar.MONDAY, 10)),
            event("t8", "SCREEN_ON", localTime(Calendar.TUESDAY, 8)),
            event("w8", "SCREEN_ON", localTime(Calendar.WEDNESDAY, 8))
        )
        val suggestion = TriggerTimingPredictor().suggest(events).single()
        assertTrue(suggestion.description.contains("08:00"))
        assertTrue(!suggestion.description.contains("Mon"))
    }

    @Test fun ignoresUiCaptureEventsAsTriggerTimingEvidence() {
        val events = (0..3).map { day ->
            event("ui$day", "UI_NODE_CLICKED", timestamp(day, 7))
        }
        assertTrue(TriggerTimingPredictor().suggest(events).isEmpty())
    }

    private fun timestamp(dayOffset: Int, hour: Int): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun event(id: String, type: String, timestamp: Long) =
        DeviceEvent(id, type, "test", timestamp, type)
}
