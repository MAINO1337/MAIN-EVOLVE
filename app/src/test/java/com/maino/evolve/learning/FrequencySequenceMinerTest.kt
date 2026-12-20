package com.maino.evolve.learning

import com.maino.evolve.learning.domain.miner.FrequencySequenceMiner
import com.maino.evolve.learning.domain.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class FrequencySequenceMinerTest {
    @Test fun detectsSequenceAcrossDistinctSessions() = runBlocking {
        val base = Instant.parse("2026-01-01T10:00:00Z")
        val sessions = List(4) { index ->
            val start = base.plusSeconds(index * 86_400L)
            ActivitySession(
                sessionId = "session-$index",
                start = start, end = start.plusSeconds(20),
                events = listOf(
                    ActivityEvent(timestamp = start, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"),
                    ActivityEvent(timestamp = start.plusSeconds(5), type = EventType.UI_CLICK, packageName = "com.example.mail", viewIdResourceName = "compose")
                ),
                primaryPackage = "com.example.mail", durationMs = 20_000
            )
        }
        val patterns = FrequencySequenceMiner(minSupport = 3).mine(sessions)
        assertTrue(patterns.any { it.support == 4 && it.evidenceQuality == EvidenceQuality.UI_INTERACTION })
    }

    @Test fun repeatedSequenceInsideOneSessionCountsOnlyOnce() = runBlocking {
        val start = Instant.parse("2026-01-01T10:00:00Z")
        val events = buildList {
            repeat(3) { i ->
                val at = start.plusSeconds(i * 10L)
                add(ActivityEvent(timestamp = at, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"))
                add(ActivityEvent(timestamp = at.plusSeconds(1), type = EventType.UI_CLICK, packageName = "com.example.mail", viewIdResourceName = "compose"))
            }
        }
        val session = ActivitySession("single", start, start.plusSeconds(30), events, "com.example.mail", 30_000)
        val patterns = FrequencySequenceMiner(minSupport = 2).mine(listOf(session))
        assertTrue(patterns.isEmpty())
    }
    @Test fun repeatedSessionsOnOneDateDoNotInflateRoutineSupport() = runBlocking {
        val base = Instant.parse("2026-01-01T08:00:00Z")
        val sessions = List(5) { index ->
            val start = base.plusSeconds(index * 900L)
            ActivitySession(
                sessionId = "same-day-$index",
                start = start,
                end = start.plusSeconds(10),
                events = listOf(
                    ActivityEvent(timestamp = start, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"),
                    ActivityEvent(timestamp = start.plusSeconds(2), type = EventType.UI_CLICK, packageName = "com.example.mail", viewIdResourceName = "compose")
                ),
                primaryPackage = "com.example.mail",
                durationMs = 10_000
            )
        }

        val patterns = FrequencySequenceMiner(minSupport = 3).mine(sessions)
        assertTrue("One calendar date must not satisfy recurring-pattern support", patterns.isEmpty())
    }

    @Test fun countsOneOccurrencePerDateAcrossDifferentSessions() = runBlocking {
        val base = Instant.parse("2026-01-01T08:00:00Z")
        val sessions = List(4) { index ->
            val start = base.plusSeconds(index * 86_400L)
            ActivitySession(
                sessionId = "daily-$index",
                start = start,
                end = start.plusSeconds(10),
                events = listOf(
                    ActivityEvent(timestamp = start, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"),
                    ActivityEvent(timestamp = start.plusSeconds(2), type = EventType.UI_CLICK, packageName = "com.example.mail", viewIdResourceName = "compose")
                ),
                primaryPackage = "com.example.mail",
                durationMs = 10_000
            )
        }

        val patterns = FrequencySequenceMiner(minSupport = 3).mine(sessions)
        assertTrue(patterns.any { it.support == 4 })
    }

    @Test fun routineTimeWindowDoesNotSplitAtAdjacentHourBoundary() = runBlocking {
        val starts = listOf(
            Instant.parse("2026-01-05T08:55:00Z"),
            Instant.parse("2026-01-06T09:05:00Z"),
            Instant.parse("2026-01-07T09:10:00Z")
        )
        val sessions = starts.mapIndexed { index, start ->
            ActivitySession(
                sessionId = "boundary-$index",
                start = start,
                end = start.plusSeconds(10),
                events = listOf(
                    ActivityEvent(timestamp = start, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"),
                    ActivityEvent(timestamp = start.plusSeconds(2), type = EventType.UI_CLICK, packageName = "com.example.mail", viewIdResourceName = "compose")
                ),
                primaryPackage = "com.example.mail",
                durationMs = 10_000
            )
        }

        val pattern = FrequencySequenceMiner(minSupport = 3, zoneId = java.time.ZoneId.of("UTC"))
            .mine(sessions)
            .first { it.support == 3 }
        assertNotNull(pattern.timeOfDayHint)
        assertTrue(pattern.timeOfDayHint!!.startHour in 8..9)
        assertEquals(setOf(1, 2, 3), pattern.timeOfDayHint!!.daysOfWeek)
    }

    @Test fun labelsAppSwitchOnlySequencesAsWeakTaskEvidence() = runBlocking {
        val base = Instant.parse("2026-02-01T08:00:00Z")
        val sessions = List(3) { index ->
            val start = base.plusSeconds(index * 86_400L)
            ActivitySession(
                sessionId = "switch-only-$index",
                start = start,
                end = start.plusSeconds(20),
                events = listOf(
                    ActivityEvent(timestamp = start, type = EventType.APP_FOREGROUND, packageName = "com.example.mail"),
                    ActivityEvent(timestamp = start.plusSeconds(5), type = EventType.APP_BACKGROUND, packageName = "com.example.mail")
                ),
                primaryPackage = "com.example.mail",
                durationMs = 20_000
            )
        }

        val pattern = FrequencySequenceMiner(minSupport = 3).mine(sessions)
            .first { it.support == 3 }
        assertTrue(pattern.inferredPurpose.orEmpty().contains("app-switch pattern"))
        assertTrue(pattern.inferredPurpose.orEmpty().contains("no UI interaction evidence"))
        assertEquals(EvidenceQuality.APP_TRANSITION_ONLY, pattern.evidenceQuality)
    }

}
