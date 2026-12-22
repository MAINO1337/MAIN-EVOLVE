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

    @Test fun rejectsThreeSessionsClusteredOnOnlyOneOrTwoDays() {
        val hour = 60L * 60L * 1000L
        val sameDay = analyzer.analyse(listOf(
            session(43_200_000L),
            session(43_200_000L + 2 * hour),
            session(43_200_000L + 4 * hour)
        ))
        assertTrue(sameDay.isEmpty())

        val onlyTwoDays = analyzer.analyse(listOf(
            session(43_200_000L),
            session(43_200_000L + 86_400_000L),
            session(43_200_000L + 86_400_000L + 2 * hour)
        ))
        assertTrue(onlyTwoDays.isEmpty())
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

    @Test fun doesNotMergeDifferentEventOrdersIntoOneRecurringPattern() {
        val day = 86_400_000L
        fun orderedSession(start: Long, suffix: String, types: List<String>): TaskSession {
            val events = types.mapIndexed { index, type ->
                DeviceEvent("$suffix-$index", type, "test", start + index, "")
            }
            return TaskSession(start, start + types.size, events, types, "")
        }
        val firstOrder = listOf("SCREEN_ON", "NETWORK_AVAILABLE", "SCREEN_OFF")
        val secondOrder = listOf("SCREEN_ON", "SCREEN_OFF", "NETWORK_AVAILABLE")
        val sessions = listOf(
            orderedSession(1_000_000L, "a", firstOrder),
            orderedSession(1_000_000L + day, "b", firstOrder),
            orderedSession(1_000_000L + 2 * day, "c", firstOrder),
            orderedSession(5_000_000L, "d", secondOrder),
            orderedSession(5_000_000L + day, "e", secondOrder),
            orderedSession(5_000_000L + 2 * day, "f", secondOrder)
        )
        val result = analyzer.analyse(sessions)
        assertEquals(2, result.size)
        assertTrue(result.any { it.eventSignature == "SCREEN_ON|NETWORK_AVAILABLE|SCREEN_OFF" })
        assertTrue(result.any { it.eventSignature == "SCREEN_ON|SCREEN_OFF|NETWORK_AVAILABLE" })
    }


    @Test fun doesNotMergeIdenticalEventShapesAcrossDifferentAppContexts() {
        val day = 86_400_000L
        val result = analyzer.analyse(listOf(
            session(1_000_000L, "mail", "app=com.example.mail"),
            session(1_000_000L + day, "maps", "app=com.example.maps"),
            session(1_000_000L + 2 * day, "calendar", "app=com.example.calendar")
        ))
        assertTrue("Different app contexts are not evidence of one repeated task", result.isEmpty())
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
