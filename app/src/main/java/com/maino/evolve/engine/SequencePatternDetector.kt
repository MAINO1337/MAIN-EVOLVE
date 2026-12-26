package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

enum class PatternConfidenceLevel { LOW, MEDIUM, HIGH }

data class PatternSequence(
    val firstEventType: String,
    val secondEventType: String,
    val occurrences: Int,
    val confidence: Double,
    /** Number of valid adjacent transitions in the analysed history. */
    val transitionBaseCount: Int = occurrences
) {
    val key: String get() = "$firstEventType -> $secondEventType"
    /** Evidence tier, not a calibrated probability that the inferred intent is correct. */
    val confidenceLevel: PatternConfidenceLevel
        get() = when {
            confidence >= 0.70 -> PatternConfidenceLevel.HIGH
            confidence >= 0.40 -> PatternConfidenceLevel.MEDIUM
            else -> PatternConfidenceLevel.LOW
        }
    val evidenceSummary: String
        get() = "$occurrences matching transitions out of $transitionBaseCount valid adjacent transitions."
}

/**
 * Finds recurring adjacent event transitions from local event history.
 *
 * Confidence combines repeat support with specificity: a frequently repeated
 * pair is weaker evidence when it is only a small fraction of all transitions.
 * This is a deterministic evidence score, not a statistical probability or
 * proof of user intent. Candidate workflows still require user review.
 */
class SequencePatternDetector {
    fun detect(
        events: List<DeviceEvent>,
        minimumOccurrences: Int = 2,
        maximumGapMillis: Long = DEFAULT_MAXIMUM_GAP_MILLIS
    ): List<PatternSequence> {
        require(minimumOccurrences >= 2) { "minimumOccurrences must be at least 2" }
        require(maximumGapMillis > 0L) { "maximumGapMillis must be positive" }

        val ordered = events
            .filter { it.timestamp > 0L && it.type.isNotBlank() }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }.thenBy { it.id })
        val transitions = ordered.zipWithNext().filter { (first, second) ->
            val gap = second.timestamp - first.timestamp
            gap >= 0L && gap <= maximumGapMillis
        }
        val transitionCount = transitions.size
        if (transitionCount == 0) return emptyList()

        return transitions.groupBy { (first, second) -> first.type to second.type }
            .mapNotNull { (pair, matches) ->
                if (matches.size < minimumOccurrences) null
                else {
                    val support = matches.size.toDouble()
                    val repeatSupport = support / (support + 1.0)
                    val specificity = support / transitionCount.toDouble()
                    val evidenceScore = (repeatSupport * specificity).coerceIn(0.0, 0.9)
                    PatternSequence(
                        firstEventType = pair.first,
                        secondEventType = pair.second,
                        occurrences = matches.size,
                        confidence = evidenceScore,
                        transitionBaseCount = transitionCount
                    )
                }
            }
            .sortedWith(compareByDescending<PatternSequence> { it.confidence }
                .thenByDescending { it.occurrences }
                .thenBy { it.key })
    }

    companion object {
        /** Conservative task-adjacency window; recurrence learning is separate. */
        const val DEFAULT_MAXIMUM_GAP_MILLIS = 30L * 60L * 1000L
    }
}
