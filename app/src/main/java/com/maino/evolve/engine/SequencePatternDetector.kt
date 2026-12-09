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

/** Finds recurring adjacent event transitions from local event history. */
class SequencePatternDetector {
    fun detect(events: List<DeviceEvent>, minimumOccurrences: Int = 2): List<PatternSequence> {
        require(minimumOccurrences >= 2)
        val ordered = events.sortedBy { it.timestamp }
        return ordered.zipWithNext().groupBy { (first, second) -> first.type to second.type }
            .mapNotNull { (pair, matches) ->
                if (matches.size < minimumOccurrences) null
                else PatternSequence(pair.first, pair.second, matches.size,
                    (matches.size.toDouble() / (matches.size + 1)).coerceAtMost(0.9))
            }.sortedByDescending { it.occurrences }
    }
}
