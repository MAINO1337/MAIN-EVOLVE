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

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMinimumBelowTwo() {
        SequencePatternDetector().detect(emptyList(), 1)
    }
}
