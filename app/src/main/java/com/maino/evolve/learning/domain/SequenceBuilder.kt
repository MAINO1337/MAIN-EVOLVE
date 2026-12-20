package com.maino.evolve.learning.domain

import com.maino.evolve.learning.domain.model.ActivityEvent
import com.maino.evolve.learning.domain.model.ActivitySession
import java.time.Duration
import java.time.Instant
import java.util.UUID

class SequenceBuilder(
    private val maxGap: Duration = Duration.ofSeconds(90),
    private val minEvents: Int = 2
) {
    init {
        require(!maxGap.isNegative && !maxGap.isZero)
        require(minEvents >= 1)
    }

    fun buildSessions(events: List<ActivityEvent>): List<ActivitySession> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.timestamp }
        val sessions = mutableListOf<ActivitySession>()
        var current = mutableListOf<ActivityEvent>()
        var sessionStart = sorted.first().timestamp

        for (event in sorted) {
            val previous = current.lastOrNull()
            if (previous != null && Duration.between(previous.timestamp, event.timestamp) > maxGap) {
                flush(current, sessionStart, sessions)
                current = mutableListOf()
                sessionStart = event.timestamp
            }
            current.add(event)
        }
        flush(current, sessionStart, sessions)
        return sessions
    }

    private fun flush(
        events: List<ActivityEvent>,
        start: Instant,
        out: MutableList<ActivitySession>
    ) {
        if (events.size < minEvents) return
        val end = events.last().timestamp
        val primaryPackage = events.mapNotNull { it.packageName }
            .groupingBy { it }.eachCount()
            .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })?.key
        val sessionId = UUID.randomUUID().toString()
        out += ActivitySession(
            sessionId = sessionId,
            start = start,
            end = end,
            events = events.map { it.copy(sessionId = sessionId) },
            primaryPackage = primaryPackage,
            durationMs = Duration.between(start, end).toMillis().coerceAtLeast(0)
        )
    }
}
