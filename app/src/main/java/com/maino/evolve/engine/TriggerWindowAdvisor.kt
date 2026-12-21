package com.maino.evolve.engine

/**
 * A bounded display estimate around a recurrence prediction.
 *
 * This is a review aid, not a scheduler or a guarantee that an event will occur
 * inside the interval. The tolerance is derived from observed median deviation
 * and capped to avoid presenting an implausibly broad automation trigger.
 */
data class TriggerWindowEstimate(
    val eventType: String,
    val expectedAtMillis: Long,
    val earliestAtMillis: Long,
    val latestAtMillis: Long,
    val confidence: Double,
    val confidenceBand: ConfidenceBand,
    val observations: Int
) {
    enum class ConfidenceBand { LOW, MODERATE, HIGH }
}

class TriggerWindowAdvisor(
    private val minimumToleranceMillis: Long = DEFAULT_MINIMUM_TOLERANCE_MILLIS,
    private val maximumToleranceRatio: Double = DEFAULT_MAXIMUM_TOLERANCE_RATIO
) {
    init {
        require(minimumToleranceMillis > 0L) { "minimumToleranceMillis must be positive." }
        require(maximumToleranceRatio in 0.0..0.5) { "maximumToleranceRatio must be between 0 and 0.5." }
    }

    fun estimate(predictions: List<RecurrencePrediction>): List<TriggerWindowEstimate> =
        predictions.asSequence()
            .filter {
                it.eventType.isNotBlank() && it.observations >= 3 &&
                    it.medianIntervalMillis > 0L && it.nextExpectedTimestamp > 0L &&
                    it.confidence.isFinite() && it.intervalDeviationRatio.isFinite()
            }
            .map { prediction ->
                val ratio = prediction.intervalDeviationRatio.coerceIn(0.0, 1.0)
                val derivedTolerance = (prediction.medianIntervalMillis.toDouble() * ratio)
                    .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
                val maximumTolerance = (prediction.medianIntervalMillis.toDouble() * maximumToleranceRatio)
                    .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
                val tolerance = maxOf(minimumToleranceMillis, derivedTolerance)
                    .coerceAtMost(maximumTolerance.coerceAtLeast(minimumToleranceMillis))
                val earliest = (prediction.nextExpectedTimestamp - tolerance).coerceAtLeast(1L)
                val latest = if (Long.MAX_VALUE - prediction.nextExpectedTimestamp < tolerance) {
                    Long.MAX_VALUE
                } else {
                    prediction.nextExpectedTimestamp + tolerance
                }
                val confidence = prediction.confidence.coerceIn(0.0, 1.0)
                val band = when {
                    confidence >= HIGH_CONFIDENCE_THRESHOLD -> TriggerWindowEstimate.ConfidenceBand.HIGH
                    confidence >= MODERATE_CONFIDENCE_THRESHOLD -> TriggerWindowEstimate.ConfidenceBand.MODERATE
                    else -> TriggerWindowEstimate.ConfidenceBand.LOW
                }
                TriggerWindowEstimate(
                    eventType = prediction.eventType,
                    expectedAtMillis = prediction.nextExpectedTimestamp,
                    earliestAtMillis = minOf(earliest, prediction.nextExpectedTimestamp),
                    latestAtMillis = maxOf(latest, prediction.nextExpectedTimestamp),
                    confidence = confidence,
                    confidenceBand = band,
                    observations = prediction.observations
                )
            }
            .sortedWith(compareByDescending<TriggerWindowEstimate> { it.confidence }
                .thenBy { it.expectedAtMillis }
                .thenBy { it.eventType })
            .toList()

    companion object {
        const val DEFAULT_MINIMUM_TOLERANCE_MILLIS = 60_000L
        const val DEFAULT_MAXIMUM_TOLERANCE_RATIO = 0.25
        const val MODERATE_CONFIDENCE_THRESHOLD = 0.45
        const val HIGH_CONFIDENCE_THRESHOLD = 0.70
    }
}
