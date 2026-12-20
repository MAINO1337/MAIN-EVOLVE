package com.maino.evolve.learning.domain.miner

import com.maino.evolve.learning.domain.model.*
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

fun interface PatternMiner {
    suspend fun mine(sessions: List<ActivitySession>): List<CandidatePattern>
}

/**
 * Mines contiguous, bounded subsequences. Each candidate contributes at most once
 * per session, so repeated taps inside one session cannot inflate support.
 */
class FrequencySequenceMiner(
    private val minSupport: Int = 3,
    private val maxLength: Int = 6,
    private val maxGapMs: Long = 120_000L,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : PatternMiner {

    init {
        require(minSupport >= 2)
        require(maxLength >= 2)
        require(maxGapMs > 0)
    }

    override suspend fun mine(sessions: List<ActivitySession>): List<CandidatePattern> {
        if (sessions.isEmpty()) return emptyList()
        val occurrences = linkedMapOf<List<NormalisedAction>, MutableMap<java.time.LocalDate, Instant>>()

        sessions.forEach { session ->
            val actions = session.events.sortedBy { it.timestamp }.mapNotNull(::normalise)
            val seenInSession = hashSetOf<List<NormalisedAction>>()
            for (length in 2..minOf(maxLength, actions.size)) {
                for (start in 0..(actions.size - length)) {
                    val slice = actions.subList(start, start + length)
                    val withinGap = slice.zipWithNext().all { (a, b) ->
                        val aTime = a.second
                        val bTime = b.second
                        bTime.toEpochMilli() - aTime.toEpochMilli() <= maxGapMs
                    }
                    if (!withinGap) continue
                    val sequence = slice.map { it.first }
                    if (seenInSession.add(sequence)) {
                        val firstOccurrence = slice.first().second
                        val date = firstOccurrence.atZone(zoneId).toLocalDate()
                        occurrences.getOrPut(sequence) { linkedMapOf() }
                            .putIfAbsent(date, firstOccurrence)
                    }
                }
            }
        }

        val distinctObservationDates = sessions.map { it.start.atZone(zoneId).toLocalDate() }.distinct().size
        return occurrences.mapNotNull { (sequence, byDate) ->
            val times = byDate.values.toList()
            if (times.size < minSupport) return@mapNotNull null
            val window = dominantTimeWindow(times)
            val supportRatio = (times.size.toFloat() / distinctObservationDates.coerceAtLeast(1)).coerceIn(0f, 1f)
            val temporalRegularity = temporalRegularity(times)
            val confidence = (supportRatio * 0.7f + temporalRegularity * 0.3f).coerceIn(0f, 1f)
            val triggers = buildList {
                if (window != null) add(
                    TriggerCandidate(
                        TriggerKind.TIME_OF_DAY,
                        "Usually between ${window.startHour}:00 and ${window.endHour}:00",
                        (0.45f + temporalRegularity * 0.4f).coerceIn(0f, 0.85f)
                    )
                )
                if (sequence.firstOrNull()?.type == EventType.APP_FOREGROUND) add(
                    TriggerCandidate(
                        TriggerKind.APP_TRANSITION,
                        "After opening ${sequence.first().packageName ?: "an app"}",
                        0.5f
                    )
                )
            }
            val stablePatternId = UUID.nameUUIDFromBytes(
                ("maino-evolve-pattern:" + sequence.joinToString("|") {
                    "${it.type.name}:${it.packageName.orEmpty()}:${it.semanticLabel}"
                }).toByteArray(Charsets.UTF_8)
            ).toString()
            val evidenceQuality = when {
                sequence.any { it.type == EventType.UI_CLICK || it.type == EventType.NOTIFICATION_ACTION } ->
                    EvidenceQuality.UI_INTERACTION
                sequence.all { it.type == EventType.APP_FOREGROUND || it.type == EventType.APP_BACKGROUND } ->
                    EvidenceQuality.APP_TRANSITION_ONLY
                else -> EvidenceQuality.MIXED
            }
            CandidatePattern(
                id = stablePatternId,
                sequence = sequence,
                support = times.size,
                confidence = confidence,
                possibleTriggers = triggers,
                inferredPurpose = (if (sequence.any {
                    it.type == EventType.UI_CLICK || it.type == EventType.NOTIFICATION_ACTION
                }) "Repeated task pattern: " else "Repeated app-switch pattern (no UI interaction evidence): ") +
                    sequence.joinToString(" → ") { it.semanticLabel },
                timeOfDayHint = window,
                locationHint = null,
                firstSeen = times.minOrNull() ?: Instant.EPOCH,
                lastSeen = times.maxOrNull() ?: Instant.EPOCH,
                evidenceQuality = evidenceQuality
            )
        }.sortedWith(compareByDescending<CandidatePattern> { it.confidence }.thenByDescending { it.support })
    }

    private fun normalise(event: ActivityEvent): Pair<NormalisedAction, Instant>? {
        val action = when (event.type) {
            EventType.APP_FOREGROUND -> NormalisedAction(
                event.type, event.packageName,
                "Open:${event.packageName?.substringAfterLast('.') ?: "app"}"
            )
            EventType.APP_BACKGROUND -> NormalisedAction(
                event.type, event.packageName,
                "Background:${event.packageName?.substringAfterLast('.') ?: "app"}"
            )
            EventType.NOTIFICATION_ACTION -> NormalisedAction(
                event.type, event.packageName, "NotificationAction"
            )
            EventType.UI_CLICK -> {
                val safeTarget = event.viewIdResourceName ?: return null
                NormalisedAction(event.type, event.packageName, "Click:$safeTarget")
            }
            EventType.SCREEN_ON,
            EventType.SCREEN_OFF,
            EventType.CONNECTIVITY_CHANGE,
            EventType.BATTERY_LEVEL,
            EventType.CUSTOM -> NormalisedAction(
                event.type,
                null,
                "DeviceSignal:${event.extras["signal_type"] ?: event.type.name}",
                event.extras.filterKeys { it in setOf("wifi", "validated", "percent", "plugged") }
            )
            else -> return null
        }
        return action to event.timestamp
    }

    private fun dominantTimeWindow(times: List<Instant>): TimeWindow? {
        if (times.size < minSupport) return null
        val local = times.map { it.atZone(zoneId) }
        val hour = dominantHour(local.map { it.hour }) ?: return null
        // Treat observations immediately either side of an hour boundary as
        // one routine instead of splitting (for example) 08:55 and 09:05.
        val days = local.filter { circularHourDistance(it.hour, hour) <= 1 }
            .map { it.dayOfWeek.value }.toSet()
        return TimeWindow(hour, (hour + 1) % 24, days.ifEmpty { (1..7).toSet() })
    }

    private fun temporalRegularity(times: List<Instant>): Float {
        if (times.size < 2) return 0f
        val hour = dominantHour(times.map { it.atZone(zoneId).hour }) ?: return 0f
        val matching = times.count { circularHourDistance(it.atZone(zoneId).hour, hour) <= 1 }
        return matching.toFloat() / times.size.toFloat()
    }

    private fun dominantHour(hours: List<Int>): Int? {
        if (hours.isEmpty()) return null
        return (0..23).map { candidate ->
            val distances = hours.map { circularHourDistance(it, candidate) }
            Triple(candidate, distances.count { it <= 1 }, distances.sum())
        }.minWithOrNull(
            compareByDescending<Triple<Int, Int, Int>> { it.second }
                .thenBy { it.third }
                .thenBy { it.first }
        )?.first
    }

    private fun circularHourDistance(first: Int, second: Int): Int {
        val direct = kotlin.math.abs(first - second)
        return minOf(direct, 24 - direct)
    }
}
