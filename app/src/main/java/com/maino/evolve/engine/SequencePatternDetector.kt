package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class PatternSequence(
    val firstEventType: String,
    val secondEventType: String,
    val occurrences: Int,
    val confidence: Double
) {
    val key: String get() = "$firstEventType -> $secondEventType"
}

/**
 * Finds recurring adjacent event transitions from local event history.
 *
 * A transition is only considered when its two events are close enough in
 * time to plausibly belong to the same user/device task. This prevents an
 * event at the start of the day being paired with an unrelated event hours
 * later simply because no other signal was recorded in between.
 */
class SequencePatternDetector {
    fun detect(
        events: List<DeviceEvent>,
        minimumOccurrences: Int = 2,
        maximumGapMillis: Long = DEFAULT_MAXIMUM_GAP_MILLIS
    ): List<PatternSequence> {
        require(minimumOccurrences >= 2) { "minimumOccurrences must be at least 2" }
        return detectInternal(events, minimumOccurrences, maximumGapMillis)
    }

    /** A single explicit user-captured task is reviewable evidence, not recurrence proof. */
    fun detectSingleOccurrence(
        events: List<DeviceEvent>,
        maximumGapMillis: Long = DEFAULT_MAXIMUM_GAP_MILLIS
    ): List<PatternSequence> = detectInternal(events, 1, maximumGapMillis)

    private fun detectInternal(
        events: List<DeviceEvent>,
        minimumOccurrences: Int,
        maximumGapMillis: Long
    ): List<PatternSequence> {
        require(minimumOccurrences >= 1) { "minimumOccurrences must be at least 1" }
        require(maximumGapMillis > 0L) { "maximumGapMillis must be positive" }

        // Reject malformed records before sorting so negative/future-corrupt timestamps
        // cannot create overflowed gaps or meaningless event signatures.
        val ordered = events
            .filter { it.timestamp > 0L && it.type.isNotBlank() }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }.thenBy { it.id })
        val transitions = ordered.zipWithNext().filter { (first, second) ->
            val gap = second.timestamp - first.timestamp
            gap >= 0L && gap <= maximumGapMillis
        }

        return transitions.groupBy { (first, second) -> first.type to second.type }
            .mapNotNull { (pair, matches) ->
                if (matches.size < minimumOccurrences) null
                else PatternSequence(
                    pair.first,
                    pair.second,
                    matches.size,
                    (matches.size.toDouble() / (matches.size + 1)).coerceAtMost(0.9)
                )
            }
            .sortedWith(compareByDescending<PatternSequence> { it.occurrences }.thenBy { it.key })
    }

    companion object {
        /** Conservative task-adjacency window; recurrence learning is separate. */
        const val DEFAULT_MAXIMUM_GAP_MILLIS = 30L * 60L * 1000L
    }
}
