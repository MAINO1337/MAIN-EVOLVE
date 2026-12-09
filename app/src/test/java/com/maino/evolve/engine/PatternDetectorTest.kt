package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class PatternDetectorTest {
    @Test fun requiresMinimumOccurrences() {
        val events = (1..2).map { DeviceEvent("$it", "SCREEN_ON", "test", it.toLong(), "screen on") }
        assertTrue(PatternDetector().detect(events).isEmpty())
    }

    @Test fun detectsRepeatedEventAndBoundsConfidence() {
        val events = (1..5).map { DeviceEvent("$it", "NETWORK_LOST", "test", it.toLong(), "lost") }
        val finding = PatternDetector().detect(events).single()
        assertEquals(5, finding.count)
        assertTrue(finding.confidence in 0.0..0.95)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidMinimumOccurrences() {
        PatternDetector().detect(emptyList(), 1)
    }
}
