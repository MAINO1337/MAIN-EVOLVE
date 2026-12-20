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
    }
}
