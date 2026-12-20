package com.maino.evolve.learning

import com.maino.evolve.learning.domain.miner.TemporalRoutineDetector
import com.maino.evolve.learning.domain.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class TemporalRoutineDetectorTest {
    @Test fun routineRequiresRepeatedSessionsInSameHourAndWeekday() = runBlocking {
        val base = Instant.parse("2026-01-05T08:00:00Z") // Monday
        val sessions = List(4) { index ->
            val start = base.plusSeconds(index * 7L * 86_400L)
            ActivitySession("s$index", start, start.plusSeconds(30), emptyList(), "com.example.mail", 30_000)
        }
        val patterns = TemporalRoutineDetector(minSupport = 4, zoneId = ZoneOffset.UTC).mine(sessions)
        assertEquals(1, patterns.size)
        assertEquals(setOf(1), patterns.single().timeOfDayHint?.daysOfWeek)
        assertEquals(4, patterns.single().support)
        assertEquals(EvidenceQuality.APP_TRANSITION_ONLY, patterns.single().evidenceQuality)
    }

    @Test fun repeatedLaunchesOnOneDateDoNotInflateRoutineSupport() = runBlocking {
        val base = Instant.parse("2026-01-05T08:00:00Z")
        val sessions = List(5) { index ->
            val start = base.plusSeconds(index * 5L * 60L)
            ActivitySession("same-day-$index", start, start.plusSeconds(30), emptyList(), "com.example.mail", 30_000)
        }
        val patterns = TemporalRoutineDetector(minSupport = 4, zoneId = ZoneOffset.UTC).mine(sessions)
        assertTrue(patterns.isEmpty())
    }

    @Test fun routineClustersAcrossAdjacentHourBoundaryWithinTolerance() = runBlocking {
        val starts = listOf(
            "2026-01-05T08:55:00Z",
            "2026-01-06T09:05:00Z",
            "2026-01-07T08:58:00Z",
            "2026-01-08T09:02:00Z"
        )
        val sessions = starts.mapIndexed { index, value ->
            val start = Instant.parse(value)
            ActivitySession("boundary-$index", start, start.plusSeconds(30), emptyList(), "com.example.mail", 30_000)
        }

        val patterns = TemporalRoutineDetector(minSupport = 4, zoneId = ZoneOffset.UTC).mine(sessions)

        assertEquals(1, patterns.size)
        assertEquals(4, patterns.single().support)
        assertEquals(9, patterns.single().timeOfDayHint?.startHour)
        assertTrue(patterns.single().possibleTriggers.first().description.contains("09:00"))
    }

    @Test fun routineDoesNotMergeOccurrencesOutsideTheConfiguredTolerance() = runBlocking {
        val starts = listOf(
            "2026-01-05T08:00:00Z",
            "2026-01-06T09:00:00Z",
            "2026-01-07T08:00:00Z",
            "2026-01-08T09:00:00Z"
        )
        val sessions = starts.mapIndexed { index, value ->
            val start = Instant.parse(value)
            ActivitySession("separate-$index", start, start.plusSeconds(30), emptyList(), "com.example.mail", 30_000)
        }

        val patterns = TemporalRoutineDetector(minSupport = 3, zoneId = ZoneOffset.UTC).mine(sessions)

        assertTrue(patterns.isEmpty())
    }

    @Test fun routineAggregatesSupportAcrossDifferentWeekdays() = runBlocking {
        val starts = listOf(
            "2026-01-05T08:05:00Z", // Monday
            "2026-01-06T08:10:00Z", // Tuesday
            "2026-01-07T08:15:00Z", // Wednesday
            "2026-01-08T08:20:00Z"  // Thursday
        )
        val sessions = starts.mapIndexed { index, value ->
            val start = Instant.parse(value)
            ActivitySession("weekday-$index", start, start.plusSeconds(30), emptyList(), "com.example.mail", 30_000)
        }
        val patterns = TemporalRoutineDetector(minSupport = 4, zoneId = ZoneOffset.UTC).mine(sessions)
        assertEquals(1, patterns.size)
        assertEquals(setOf(1, 2, 3, 4), patterns.single().timeOfDayHint?.daysOfWeek)
        assertEquals(
            java.util.UUID.nameUUIDFromBytes(
                "maino-evolve-routine:8:com.example.mail".toByteArray(Charsets.UTF_8)
            ).toString(),
            patterns.single().id
        )
        assertEquals(4, patterns.single().support)
        assertTrue(patterns.single().possibleTriggers.last().description.contains("Monday"))
    }
}
