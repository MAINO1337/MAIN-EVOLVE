package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class SequencePatternDetectorTest {
    @Test fun detectsRepeatedAdjacentTransitionsInTimeOrder() {
        val events = listOf(
            DeviceEvent("4", "NETWORK_LOST", "test", 4, ""),
            DeviceEvent("2", "NETWORK_LOST", "test", 2, ""),
            DeviceEvent("3", "NETWORK_AVAILABLE", "test", 3, ""),
            DeviceEvent("1", "NETWORK_AVAILABLE", "test", 1, "")
        )
        val ordered = listOf(
            DeviceEvent("1", "NETWORK_AVAILABLE", "test", 1, ""),
            DeviceEvent("2", "NETWORK_LOST", "test", 2, ""),
            DeviceEvent("3", "NETWORK_AVAILABLE", "test", 3, ""),
            DeviceEvent("4", "NETWORK_LOST", "test", 4, "")
        )
        val pattern = SequencePatternDetector().detect(events).first()
        assertEquals("NETWORK_AVAILABLE", pattern.firstEventType)
        assertEquals("NETWORK_LOST", pattern.secondEventType)
        assertEquals(2, pattern.occurrences)
        assertEquals(pattern, SequencePatternDetector().detect(ordered).first())
    }

    @Test fun ignoresTransitionsAcrossUnrelatedTimeGaps() {
        val events = listOf(
            DeviceEvent("1", "SCREEN_ON", "test", 1_000L, ""),
            DeviceEvent("2", "POWER_CONNECTED", "test", 2_000L, ""),
            DeviceEvent("3", "SCREEN_ON", "test", 10_000_000L, ""),
            DeviceEvent("4", "POWER_CONNECTED", "test", 10_001_000L, "")
        )
        val patterns = SequencePatternDetector().detect(events, maxGapMillis = 5_000L)
        assertTrue(patterns.isEmpty())
    }

    @Test fun reportsMedianTransitionAndRecurrenceTiming() {
        val events = listOf(
            DeviceEvent("1", "A", "test", 1_000L, ""),
            DeviceEvent("2", "B", "test", 3_000L, ""),
            DeviceEvent("3", "A", "test", 11_000L, ""),
            DeviceEvent("4", "B", "test", 14_000L, ""),
            DeviceEvent("5", "A", "test", 21_000L, ""),
            DeviceEvent("6", "B", "test", 23_000L, "")
        )
        val pattern = SequencePatternDetector().detect(events, maxGapMillis = 5_000L).single()
        assertEquals(2_000L, pattern.medianTransitionMillis)
        assertEquals(10_000L, pattern.medianRecurrenceMillis)
    }

    @Test fun ignoresTransitionsSeparatedByUnrelatedLongGaps() {
        val events = listOf(
            DeviceEvent("a1", "SCREEN_ON", "test", 1_000L, ""),
            DeviceEvent("a2", "SCREEN_OFF", "test", 2_000L, ""),
            DeviceEvent("b1", "SCREEN_ON", "test", 4_000_000L, ""),
            DeviceEvent("b2", "SCREEN_OFF", "test", 4_001_000L, "")
        )
        assertTrue(SequencePatternDetector().detect(events).isEmpty())
    }

    @Test fun acceptsTransitionExactlyAtMaximumGap() {
        val events = listOf(
            DeviceEvent("a1", "POWER_CONNECTED", "test", 1_000L, ""),
            DeviceEvent("a2", "SCREEN_ON", "test", 31_000L, ""),
            DeviceEvent("b1", "POWER_CONNECTED", "test", 50_000L, ""),
            DeviceEvent("b2", "SCREEN_ON", "test", 80_000L, "")
        )
        val result = SequencePatternDetector().detect(events, maximumGapMillis = 30_000L)
        assertEquals(1, result.size)
        assertEquals(2, result.single().occurrences)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveMaximumGap() {
        SequencePatternDetector().detect(emptyList(), maximumGapMillis = 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMinimumBelowTwo() {
        SequencePatternDetector().detect(emptyList(), 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveTimeWindow() {
        SequencePatternDetector().detect(emptyList(), maxGapMillis = 0L)
    }
}
