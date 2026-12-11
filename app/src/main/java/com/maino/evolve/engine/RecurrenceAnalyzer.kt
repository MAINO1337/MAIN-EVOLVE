package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import kotlin.math.abs

data class RecurrencePrediction(
    val eventType: String,
    val observations: Int,
    val medianIntervalMillis: Long,
    val nextExpectedTimestamp: Long,
    val confidence: Double,
    val intervalDeviationRatio: Double
)

/**
 * Estimates recurrence from timestamps of the same event type. App foreground\n * signals are handled by package-aware session patterns instead, so unrelated\n * apps are never combined into one generic app-launch prediction.
 *
 * This is a statistical estimate only. It does not schedule or execute
 * automations, and it deliberately requires at least three observations.
 */
class RecurrenceAnalyzer {
    fun analyze(
        events: List<DeviceEvent>,
        minimumObservations: Int = 3,
        minimumIntervalMillis: Long = MINIMUM_INTERVAL_MILLIS,
        maximumIntervalMillis: Long = MAXIMUM_INTERVAL_MILLIS
    ): List<RecurrencePrediction> {
        require(minimumObservations >= 3) { "At least three observations are required." }
        require(minimumIntervalMillis > 0L) { "minimumIntervalMillis must be positive." }
        require(maximumIntervalMillis >= minimumIntervalMillis) {
            "maximumIntervalMillis must be greater than or equal to minimumIntervalMillis."
        }

        return events.asSequence()
            .filter { it.timestamp > 0L && it.type.isNotBlank() && it.type != "APP_FOREGROUND" }
            .groupBy { it.type }
            .mapNotNull { (type, matching) ->
                val timestamps = matching.map { it.timestamp }.distinct().sorted()
                if (timestamps.size < minimumObservations) return@mapNotNull null

                val allIntervals = timestamps.zipWithNext { earlier, later -> later - earlier }
                // Do not anchor a next-occurrence estimate after a stale or implausibly long gap.
                val latestInterval = allIntervals.lastOrNull() ?: return@mapNotNull null
                if (latestInterval !in minimumIntervalMillis..maximumIntervalMillis) return@mapNotNull null
                val intervals = allIntervals
                    .filter { it in minimumIntervalMillis..maximumIntervalMillis }
                    .sorted()
                if (intervals.size < minimumObservations - 1) return@mapNotNull null

                val median = median(intervals)
                if (median <= 0L) return@mapNotNull null
                val deviations = intervals.map { abs(it.toDouble() - median.toDouble()).toLong() }.sorted()
                val medianDeviation = median(deviations)
                val deviationRatio = (medianDeviation.toDouble() / median.toDouble()).coerceIn(0.0, 1.0)
                val sampleConfidence = (timestamps.size.toDouble() / (timestamps.size + 2.0)).coerceAtMost(0.9)
                val confidence = (sampleConfidence * (1.0 - deviationRatio)).coerceIn(0.0, 0.9)
                val latest = timestamps.last()
                if (Long.MAX_VALUE - latest < median) return@mapNotNull null

                RecurrencePrediction(
                    eventType = type,
                    observations = timestamps.size,
                    medianIntervalMillis = median,
                    nextExpectedTimestamp = latest + median,
                    confidence = confidence,
                    intervalDeviationRatio = deviationRatio
                )
            }
            .sortedWith(compareByDescending<RecurrencePrediction> { it.confidence }
                .thenByDescending { it.observations }
                .thenBy { it.eventType })
    }

    private fun median(sortedValues: List<Long>): Long {
        val middle = sortedValues.size / 2
        return if (sortedValues.size % 2 == 1) sortedValues[middle]
        else sortedValues[middle - 1] / 2L + sortedValues[middle] / 2L +
            (sortedValues[middle - 1] % 2L + sortedValues[middle] % 2L) / 2L
    }

    companion object {
        const val MINIMUM_INTERVAL_MILLIS = 60L * 1000L
        const val MAXIMUM_INTERVAL_MILLIS = 90L * 24L * 60L * 60L * 1000L
    }
}
