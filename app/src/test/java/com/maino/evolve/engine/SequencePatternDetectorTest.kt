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
            DeviceEvent("2", "POWER_CONNECTED", "test", 10_000L, ""),
            DeviceEvent("3", "SCREEN_ON", "test", 20_000L, ""),
            DeviceEvent("4", "POWER_CONNECTED", "test", 30_000L, "")
        )
        val patterns = SequencePatternDetector().detect(events, maximumGapMillis = 5_000L)
        assertTrue(patterns.isEmpty())
    }

    @Test fun doesNotExposeUnsupportedTimingStatistics() {
        val events = listOf(
            DeviceEvent("1", "A", "test", 1_000L, ""),
            DeviceEvent("2", "B", "test", 2_000L, ""),
            DeviceEvent("3", "A", "test", 3_000L, ""),
            DeviceEvent("4", "B", "test", 4_000L, "")
        )
        val pattern = SequencePatternDetector().detect(events).single()
        assertEquals("A", pattern.firstEventType)
        assertEquals("B", pattern.secondEventType)
        assertEquals(2, pattern.occurrences)
        assertTrue(pattern.confidence in 0.0..0.9)
    }

    @Test fun ignoresMalformedTimestampsAndBlankEventTypes() {
        val events = listOf(
            DeviceEvent("negative", "A", "test", -10L, ""),
            DeviceEvent("zero", "B", "test", 0L, ""),
            DeviceEvent("blank", " ", "test", 1_000L, ""),
            DeviceEvent("valid1", "A", "test", 2_000L, ""),
            DeviceEvent("valid2", "B", "test", 3_000L, ""),
            DeviceEvent("valid3", "A", "test", 4_000L, ""),
            DeviceEvent("valid4", "B", "test", 5_000L, "")
        )
        val result = SequencePatternDetector().detect(events)
        assertEquals(1, result.size)
        assertEquals("A", result.single().firstEventType)
        assertEquals("B", result.single().secondEventType)
        assertEquals(2, result.single().occurrences)
    }

    @Test fun returnsEmptyForOnlyMalformedEvents() {
        val events = listOf(
            DeviceEvent("negative", "A", "test", -1L, ""),
            DeviceEvent("blank", " ", "test", 1_000L, "")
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
        SequencePatternDetector().detect(emptyList(), maximumGapMillis = 0L)
    }
    @Test fun confidenceAccountsForHowSpecificTheRepeatedPairIs() {
        val focused = listOf(
            DeviceEvent("1", "A", "test", 1_000L, ""),
            DeviceEvent("2", "B", "test", 2_000L, ""),
            DeviceEvent("3", "A", "test", 3_000L, ""),
            DeviceEvent("4", "B", "test", 4_000L, "")
        )
        val noisy = listOf(
            DeviceEvent("1", "A", "test", 1_000L, ""),
            DeviceEvent("2", "B", "test", 2_000L, ""),
            DeviceEvent("3", "X", "test", 3_000L, ""),
            DeviceEvent("4", "Y", "test", 4_000L, ""),
            DeviceEvent("5", "A", "test", 5_000L, ""),
            DeviceEvent("6", "B", "test", 6_000L, "")
        )

        val focusedPattern = SequencePatternDetector().detect(focused).single()
        val noisyPattern = SequencePatternDetector().detect(noisy).single()

        assertEquals(2, focusedPattern.occurrences)
        assertEquals(3, focusedPattern.transitionBaseCount)
        assertEquals("2 matching transitions out of 3 valid adjacent transitions.", focusedPattern.evidenceSummary)
        assertEquals(PatternConfidenceLevel.MEDIUM, focusedPattern.confidenceLevel)
        assertTrue(focusedPattern.confidence > noisyPattern.confidence)
        assertEquals(5, noisyPattern.transitionBaseCount)
        assertEquals(PatternConfidenceLevel.LOW, noisyPattern.confidenceLevel)
    }

    @Test fun highConfidenceRequiresRepeatedSpecificEvidence() {
        val events = buildList {
            repeat(8) { index ->
                add(DeviceEvent("a$index", "A", "test", index * 3_600_000L + 1_000L, ""))
                add(DeviceEvent("b$index", "B", "test", index * 3_600_000L + 2_000L, ""))
            }
        }
        val pattern = SequencePatternDetector().detect(events).single()
        assertEquals(8, pattern.occurrences)
        assertEquals(PatternConfidenceLevel.HIGH, pattern.confidenceLevel)
    }

}
