package com.maino.evolve.learning.domain.miner

import com.maino.evolve.learning.domain.model.*
import java.time.ZoneId

/** Finds repeated app-entry routines at a similar local hour and weekday. */
class TemporalRoutineDetector(
    private val minSupport: Int = 4,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : PatternMiner {
    init { require(minSupport >= 2) }

    override suspend fun mine(sessions: List<ActivitySession>): List<CandidatePattern> {
        if (sessions.isEmpty()) return emptyList()
        // A routine is an app-entry time pattern across days, not a single
        // weekday repeated four weeks in a row. Keep weekdays as evidence on
        // the resulting trigger rather than splitting support by weekday.
        val buckets = sessions.groupBy { session ->
            val local = session.start.atZone(zoneId)
            local.hour to session.primaryPackage
        }
        return buckets.mapNotNull { (key, group) ->
            if (group.size < minSupport) return@mapNotNull null
            val (hour, _) = key
            val packageName = key.second ?: return@mapNotNull null
            val days = group.map { it.start.atZone(zoneId).dayOfWeek.value }.toSet()
            val dayNames = days.sorted().joinToString(", ") { day ->
                java.time.DayOfWeek.of(day).name.lowercase().replaceFirstChar { it.uppercase() }
            }
            val first = group.minOf { it.start }
            val last = group.maxOf { it.start }
            val supportRatio = (group.size.toFloat() / sessions.size).coerceIn(0f, 1f)
            val confidence = (0.55f + supportRatio * 0.35f).coerceIn(0f, 0.95f)
            val stableId = java.util.UUID.nameUUIDFromBytes(
                "maino-evolve-routine:$hour:$packageName".toByteArray(Charsets.UTF_8)
            ).toString()
            CandidatePattern(
                id = stableId,
                sequence = listOf(
                    NormalisedAction(
                        EventType.APP_FOREGROUND,
                        packageName,
                        "Routine:${packageName.substringAfterLast('.')}"
                    )
                ),
                support = group.size,
                confidence = confidence,
                possibleTriggers = listOf(
                    TriggerCandidate(
                        TriggerKind.TIME_OF_DAY,
                        "Around $hour:00",
                        0.75f
                    ),
                    TriggerCandidate(
                        TriggerKind.DAY_OF_WEEK,
                        "On $dayNames",
                        0.65f
                    )
                ),
                inferredPurpose = "Repeated app routine involving ${packageName.substringAfterLast('.')}",
                timeOfDayHint = TimeWindow(hour, (hour + 1) % 24, days),
                locationHint = null,
                firstSeen = first,
                lastSeen = last
            )
        }.sortedWith(compareByDescending<CandidatePattern> { it.confidence }.thenByDescending { it.support })
    }
}
