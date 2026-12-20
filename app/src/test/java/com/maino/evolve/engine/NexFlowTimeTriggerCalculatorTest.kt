package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode

class NexFlowTimeTriggerCalculatorTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(day: Int, hour: Int, minute: Int): Long =
        GregorianCalendar(utc).apply {
            set(2026, Calendar.JANUARY, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test fun dailyUsesTheNextFutureOccurrenceOnTheSameDayWhenPossible() {
        assertEquals(at(2, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "DAILY"), at(2, 7, 0), utc
        ))
        assertEquals(at(3, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "DAILY"), at(2, 8, 0), utc
        ))
    }

    @Test fun weekdaysSkipsTheWeekend() {
        // 2 Jan 2026 is Friday.
        assertEquals(at(5, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "WEEKDAYS"), at(2, 9, 0), utc
        ))
    }

    @Test fun weekendsFindsSaturdayFromMonday() {
        assertEquals(at(10, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "WEEKENDS"), at(5, 9, 0), utc
        ))
    }

    @Test fun customDaysAreMatchedByMacroDroidDayIds() {
        assertEquals(at(6, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "CUSTOM", "days" to "TUE,THU"), at(2, 9, 0), utc
        ))
    }

    @Test fun onceRequiresAnExplicitFutureTimestamp() {
        assertEquals(at(4, 8, 0), NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "ONCE", "once_at" to at(4, 8, 0).toString()), at(2, 9, 0), utc
        ))
        assertNull(NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "ONCE", "once_at" to at(1, 8, 0).toString()), at(2, 9, 0), utc
        ))
        assertNull(NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "ONCE"), at(2, 9, 0), utc
        ))
    }

    @Test fun oneShotIsStampedToTheNextLocalOccurrenceAndRepeatingSchedulesDropStaleStamps() {
        val onceFlow = AutomationFlow(
            name = "One shot",
            nodes = listOf(AutomationNode(
                type = AutomationBlockType.TIME_OF_DAY,
                config = mapOf("time" to "08:00", "repeat" to "ONCE", "once_at" to "1")
            ))
        )
        val stamped = NexFlowTimeTriggerCalculator.stampOnceTriggers(onceFlow, at(2, 9, 0), utc)
        assertEquals(at(3, 8, 0).toString(), stamped.nodes.single().config["once_at"])

        val repeatingFlow = onceFlow.copy(nodes = listOf(onceFlow.nodes.single().copy(
            config = mapOf("time" to "08:00", "repeat" to "DAILY", "once_at" to at(4, 8, 0).toString())
        )))
        val clean = NexFlowTimeTriggerCalculator.stampOnceTriggers(repeatingFlow, at(2, 9, 0), utc)
        assertNull(clean.nodes.single().config["once_at"])
    }

    @Test fun malformedTimesAndEmptyCustomDaysFailClosed() {
        assertNull(NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "25:90", "repeat" to "DAILY"), at(2, 7, 0), utc
        ))
        assertNull(NexFlowTimeTriggerCalculator.computeNextFireTime(
            mapOf("time" to "08:00", "repeat" to "CUSTOM", "days" to ""), at(2, 7, 0), utc
        ))
    }
}
