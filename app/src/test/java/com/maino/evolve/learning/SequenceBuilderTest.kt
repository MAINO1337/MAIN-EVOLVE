package com.maino.evolve.learning

import com.maino.evolve.learning.domain.SequenceBuilder
import com.maino.evolve.learning.domain.model.ActivityEvent
import com.maino.evolve.learning.domain.model.EventType
import org.junit.Assert.*
import org.junit.Test
import java.time.Duration
import java.time.Instant

class SequenceBuilderTest {
    @Test fun splitsSessionsWhenGapExceedsLimit() {
        val start = Instant.parse("2026-01-01T10:00:00Z")
        val events = listOf(
            ActivityEvent(timestamp = start, type = EventType.SCREEN_ON),
            ActivityEvent(timestamp = start.plusSeconds(10), type = EventType.SCREEN_OFF),
            ActivityEvent(timestamp = start.plusSeconds(200), type = EventType.SCREEN_ON),
            ActivityEvent(timestamp = start.plusSeconds(210), type = EventType.SCREEN_OFF)
        )
        val sessions = SequenceBuilder(Duration.ofSeconds(90)).buildSessions(events)
        assertEquals(2, sessions.size)
        assertTrue(sessions.all { it.events.all { event -> event.sessionId == it.sessionId } })
    }
}
