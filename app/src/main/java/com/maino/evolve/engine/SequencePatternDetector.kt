package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class PatternSequence(
    val firstEventType: String,
    val secondEventType: String,
    val occurrences: Int,
    val confidence: Double,
    /** Median delay from the first event to the second event in a matching sequence. */
    val medianTransitionMillis: Long = 0L,
    /** Median interval between the starts of matching sequences; null until repeated intervals exist. */
    val medianRecurrenceMillis: Long? = null
) {
    val key: String get() = "$firstEventType -> $secondEventType"
}

/**
 * Finds recurring adjacent event transitions from local event history.
 * Events separated by more than maxGapMillis are treated as unrelated sessions,
 * preventing distant events from being joined into a misleading automation pattern.
 */
class SequencePatternDetector {
    fun detect(
        events: List<DeviceEvent>,
        minimumOccurrences: Int = 2,
        maxGapMillis: Long = DEFAULT_MAX_GAP_MILLIS
    ): List<PatternSequence> {
        require(minimumOccurrences >= 2) { "minimumOccurrences must be at least 2." }
        require(maxGapMillis > 0L) { "maxGapMillis must be positive." }

        val ordered = events.sortedBy { it.timestamp }
        val transitions = ordered.zipWithNext().filter { (first, second) ->
            val gap = second.timestamp - first.timestamp
            gap in 0L..maxGapMillis
        }

        return transitions.groupBy { (first, second) -> first.type to second.type }
            .mapNotNull { (pair, matches) ->
                if (matches.size < minimumOccurrences) null
                else {
                    val transitionDelays = matches.map { (first, second) -> second.timestamp - first.timestamp }
                    val sequenceStartTimes = matches.map { it.first.timestamp }.sorted()
                    val recurrenceIntervals = sequenceStartTimes.zipWithNext { earlier, later -> later - earlier }
                    PatternSequence(
                        firstEventType = pair.first,
                        secondEventType = pair.second,
                        occurrences = matches.size,
                        confidence = (matches.size.toDouble() / (matches.size + 1)).coerceAtMost(0.9),
                        medianTransitionMillis = median(transitionDelays),
                        medianRecurrenceMillis = recurrenceIntervals.takeIf { it.isNotEmpty() }?.let(::median)
                    )
                }
            }.sortedByDescending { it.occurrences }
    }

    private fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle]
        else sorted[middle - 1] / 2L + sorted[middle] / 2L +
            (sorted[middle - 1] % 2L + sorted[middle] % 2L) / 2L
    }

    companion object {
        const val DEFAULT_MAX_GAP_MILLIS = 30L * 60L * 1000L
    }
}
