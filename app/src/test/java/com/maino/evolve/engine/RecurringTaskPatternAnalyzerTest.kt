package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringTaskPatternAnalyzerTest {
    private val analyzer = RecurringTaskPatternAnalyzer()

    private fun session(start: Long, suffix: String = "", fingerprint: String = ""): TaskSession {
        val events = listOf(
            DeviceEvent("on$suffix", "SCREEN_ON", "test", start, ""),
            DeviceEvent("off$suffix", "SCREEN_OFF", "test", start, "")
        )
        return TaskSession(start, start, events, listOf("SCREEN_ON", "SCREEN_OFF"), fingerprint)
    }

    @Test fun detectsRepeatedSessionShapeAndPredictsNextOccurrence() {
        val day = 86_400_000L
        val result = analyzer.analyse(listOf(
            session(1_000_000L, "a", "wifi=true"),
            session(1_000_000L + day, "b", "wifi=true"),
            session(1_000_000L + 2 * day, "c", "wifi=false")
        ))
        assertEquals(1, result.size)
        assertEquals(3, result.single().sessionCount)
        assertEquals(day, result.single().medianIntervalMillis)
        assertEquals(1_000_000L + 3 * day, result.single().nextExpectedTimestamp)
        assertFalse(result.single().userPurposeKnown)
        assertEquals(2, result.single().contextFingerprints.size)
    }

    @Test fun requiresThreeSessionsAndStableIntervals() {
        val day = 86_400_000L
        assertTrue(analyzer.analyse(listOf(session(1_000_000L), session(1_000_000L + day))).isEmpty())
        assertTrue(analyzer.analyse(listOf(
            session(1_000_000L), session(1_000_000L + day),
            session(1_000_000L + 20 * day)
        )).isEmpty())
    }

    @Test fun acceptsSmallTimingJitterButRejectsHighVariance() {
        val day = 86_400_000L
        val stable = analyzer.analyse(listOf(
            session(1_000_000L),
            session(1_000_000L + day),
            session(1_000_000L + 2 * day + day / 10)
        ))
        assertEquals(1, stable.size)
        assertTrue(stable.single().intervalDeviationRatio <=
            RecurringTaskPatternAnalyzer.MAX_INTERVAL_DEVIATION_RATIO)

        val unstable = analyzer.analyse(listOf(
            session(1_000_000L),
            session(1_000_000L + day),
            session(1_000_000L + 20 * day)
        ))
        assertTrue(unstable.isEmpty())
    }

    @Test fun rejectsLatestStaleGapAndInvalidBounds() {
        val day = 86_400_000L
        assertTrue(analyzer.analyse(listOf(
            session(1_000_000L), session(1_000_000L + day),
            session(1_000_000L + 2 * day), session(1_000_000L + 200 * day)
        )).isEmpty())
        assertTrue(runCatching {
            analyzer.analyse(emptyList(), minimumIntervalMillis = 0L)
        }.isFailure)
    }

    @Test fun keepsDifferentAppPackagesInSeparateRecurrenceGroups() {
        val day = 86_400_000L
        val sessions = listOf(
            session(1_000_000L, "a1", "app=com.example.alpha"),
            session(2_000_000L, "b1", "app=com.example.beta"),
            session(1_000_000L + 2 * day, "a2", "app=com.example.alpha"),
            session(2_000_000L + 2 * day, "b2", "app=com.example.beta"),
            session(1_000_000L + 4 * day, "a3", "app=com.example.alpha"),
            session(2_000_000L + 4 * day, "b3", "app=com.example.beta")
        )
        val result = analyzer.analyse(sessions)
        assertEquals(2, result.size)
        assertTrue(result.all { it.sessionCount == 3 })
        assertTrue(result.any { it.contextFingerprints.contains("app=com.example.alpha") })
        assertTrue(result.any { it.contextFingerprints.contains("app=com.example.beta") })
    }

    @Test fun doesNotOverflowNextPrediction() {
        val interval = 86_400_000L
        val base = Long.MAX_VALUE - interval + 1L
        val result = analyzer.analyse(listOf(
            session(base - interval * 2), session(base - interval), session(base)
        ))
        assertTrue(result.isEmpty())
    }
}
