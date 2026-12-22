package com.maino.evolve.engine

import java.time.Instant
import java.time.ZoneId

data class RecurringTaskPattern(
    val eventSignature: String,
    val sessionCount: Int,
    val medianIntervalMillis: Long,
    val nextExpectedTimestamp: Long,
    val intervalDeviationRatio: Double,
    val heuristicEvidenceScore: Double,
    val contextFingerprints: List<String>,
    val userPurposeKnown: Boolean = false
)

/**
 * Finds repeated session shapes across separate days/periods.
 * The result is a recurrence candidate, not a claim about user purpose.
 */
class RecurringTaskPatternAnalyzer {
    fun analyse(
        sessions: List<TaskSession>,
        minimumSessions: Int = 3,
        minimumIntervalMillis: Long = DEFAULT_MINIMUM_INTERVAL_MILLIS,
        maximumIntervalMillis: Long = DEFAULT_MAXIMUM_INTERVAL_MILLIS,
        minimumDistinctDays: Int = DEFAULT_MINIMUM_DISTINCT_DAYS
    ): List<RecurringTaskPattern> {
        require(minimumSessions >= 3) { "At least three sessions are required." }
        require(minimumIntervalMillis > 0L && maximumIntervalMillis >= minimumIntervalMillis) {
            "Invalid recurrence interval bounds."
        }
        require(minimumDistinctDays >= DEFAULT_MINIMUM_DISTINCT_DAYS) {
            "Recurrence evidence must span at least three distinct local calendar days."
        }

        return sessions
            .filter { it.startTimestamp > 0L && it.eventTypes.isNotEmpty() }
            .groupBy { session ->
                val signature = session.eventTypes.joinToString("|")
                val appContext = session.contextFingerprint.split('|')
                    .firstOrNull { it.startsWith("app=") }.orEmpty()
                signature to appContext
            }
            .mapNotNull { (groupKey, group) ->
                val signature = groupKey.first
                val ordered = group.distinctBy { it.startTimestamp }.sortedBy { it.startTimestamp }
                if (ordered.size < minimumSessions) return@mapNotNull null
                val distinctDays = ordered.map { session ->
                    Instant.ofEpochMilli(session.startTimestamp)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                }.distinct().size
                if (distinctDays < minimumDistinctDays) return@mapNotNull null

                val intervals = ordered.zipWithNext { a, b -> b.startTimestamp - a.startTimestamp }
                val latestInterval = intervals.lastOrNull() ?: return@mapNotNull null
                if (latestInterval !in minimumIntervalMillis..maximumIntervalMillis) return@mapNotNull null
                val validIntervals = intervals.filter { it in minimumIntervalMillis..maximumIntervalMillis }
                if (validIntervals.size < minimumSessions - 1) return@mapNotNull null

                val median = median(validIntervals)
                val deviations = validIntervals.map { kotlin.math.abs(it - median) }
                val mad = median(deviations)
                val deviationRatio = mad.toDouble() / median.toDouble()
                if (deviationRatio > MAX_INTERVAL_DEVIATION_RATIO) return@mapNotNull null
                val score = (0.45 + (ordered.size - minimumSessions).coerceAtMost(4) * 0.05 +
                    (1.0 - deviationRatio.coerceIn(0.0, 1.0)) * 0.15).coerceAtMost(MAX_HEURISTIC_SCORE)
                val next = if (Long.MAX_VALUE - ordered.last().startTimestamp < median) return@mapNotNull null
                    else ordered.last().startTimestamp + median

                RecurringTaskPattern(
                    eventSignature = signature,
                    sessionCount = ordered.size,
                    medianIntervalMillis = median,
                    nextExpectedTimestamp = next,
                    intervalDeviationRatio = deviationRatio,
                    heuristicEvidenceScore = score,
                    contextFingerprints = ordered.map { it.contextFingerprint }.filter { it.isNotBlank() }.distinct().take(5)
                )
            }
            .sortedWith(compareByDescending<RecurringTaskPattern> { it.heuristicEvidenceScore }
                .thenByDescending { it.sessionCount }
                .thenBy { it.eventSignature })
    }

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else sorted[middle - 1] / 2L + sorted[middle] / 2L +
            (sorted[middle - 1] % 2L + sorted[middle] % 2L) / 2L
    }

    companion object {
        const val DEFAULT_MINIMUM_INTERVAL_MILLIS = 60_000L
        const val DEFAULT_MAXIMUM_INTERVAL_MILLIS = 90L * 24L * 60L * 60L * 1000L
        const val DEFAULT_MINIMUM_DISTINCT_DAYS = 3
        const val MAX_INTERVAL_DEVIATION_RATIO = 0.35
        const val MAX_HEURISTIC_SCORE = 0.85
    }
}
