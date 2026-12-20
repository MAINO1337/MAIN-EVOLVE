package com.maino.evolve.learning.domain.miner

import com.maino.evolve.learning.domain.model.*
import java.time.DayOfWeek
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

/** Finds recurring app-entry routines with tolerance across adjacent local-hour boundaries. */
class TemporalRoutineDetector(
    private val minSupport: Int = 4,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val timeToleranceMinutes: Int = DEFAULT_TIME_TOLERANCE_MINUTES
) : PatternMiner {
    init {
        require(minSupport >= 2)
        require(timeToleranceMinutes in 1..180)
    }

    override suspend fun mine(sessions: List<ActivitySession>): List<CandidatePattern> {
        if (sessions.isEmpty()) return emptyList()
        return sessions
            .filter { !it.primaryPackage.isNullOrBlank() }
            .groupBy { it.primaryPackage!! }
            .flatMap { (packageName, packageSessions) ->
                // Multiple launches on one local date are one observation.
                val occurrences = packageSessions
                    .groupBy { it.start.atZone(zoneId).toLocalDate() }
                    .values
                    .map { sameDay -> sameDay.minBy { it.start } }
                if (occurrences.size < minSupport) return@flatMap emptyList()

                val minutes = occurrences.associateWith { session ->
                    val local = session.start.atZone(zoneId)
                    local.hour * 60 + local.minute
                }
                val bestCluster = occurrences
                    .map { anchor ->
                        occurrences.filter { candidate ->
                            abs(minutes.getValue(candidate) - minutes.getValue(anchor)) <= timeToleranceMinutes
                        }
                    }
                    .distinctBy { cluster -> cluster.map { it.sessionId }.sorted().joinToString("|") }
                    .sortedWith(
                        compareByDescending<List<ActivitySession>> { it.size }
                            .thenBy { medianMinute(it, minutes) }
                    )
                    .firstOrNull()
                    ?: return@flatMap emptyList()

                if (bestCluster.size < minSupport) return@flatMap emptyList()
                val centerMinute = medianMinute(bestCluster, minutes)
                val hour = ((centerMinute + 30) / 60).coerceIn(0, 23)
                val days = bestCluster.map { it.start.atZone(zoneId).dayOfWeek.value }.toSet()
                val dayNames = days.sorted().joinToString(", ") { day ->
                    DayOfWeek.of(day).name.lowercase().replaceFirstChar { it.uppercase() }
                }
                val first = bestCluster.minOf { it.start }
                val last = bestCluster.maxOf { it.start }
                val supportRatio = (bestCluster.size.toFloat() / occurrences.size.coerceAtLeast(1))
                    .coerceIn(0f, 1f)
                val confidence = (0.55f + supportRatio * 0.35f).coerceIn(0f, 0.95f)
                val stableId = UUID.nameUUIDFromBytes(
                    "maino-evolve-routine:$hour:$packageName".toByteArray(Charsets.UTF_8)
                ).toString()
                listOf(
                    CandidatePattern(
                        id = stableId,
                        sequence = listOf(
                            NormalisedAction(
                                EventType.APP_FOREGROUND,
                                packageName,
                                "Routine:${packageName.substringAfterLast('.')}"
                            )
                        ),
                        support = bestCluster.size,
                        confidence = confidence,
                        possibleTriggers = listOf(
                            TriggerCandidate(
                                TriggerKind.TIME_OF_DAY,
                                "Around ${hour.toString().padStart(2, '0')}:00",
                                0.75f
                            ),
                            TriggerCandidate(TriggerKind.DAY_OF_WEEK, "On $dayNames", 0.65f)
                        ),
                        inferredPurpose = "Repeated app routine involving ${packageName.substringAfterLast('.')}",
                        timeOfDayHint = TimeWindow(hour, (hour + 1) % 24, days),
                        locationHint = null,
                        firstSeen = first,
                        lastSeen = last,
                        evidenceQuality = EvidenceQuality.APP_TRANSITION_ONLY
                    )
                )
            }
            .sortedWith(compareByDescending<CandidatePattern> { it.confidence }.thenByDescending { it.support })
    }

    private fun medianMinute(
        cluster: List<ActivitySession>,
        minutes: Map<ActivitySession, Int>
    ): Int {
        val sorted = cluster.map { minutes.getValue(it) }.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2
        } else {
            sorted[middle]
        }
    }

    companion object {
        const val DEFAULT_TIME_TOLERANCE_MINUTES = 45
    }
}
