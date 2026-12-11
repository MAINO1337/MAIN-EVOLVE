package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import kotlin.math.abs

/**
 * Finds recurring device-signal habits without requiring a manual recording.
 *
 * Observations remain facts; purpose and recurrence are explicitly labelled as
 * hypotheses. This engine never creates executable actions.
 */
data class HabitHypothesis(
    val id: String,
    val eventType: String,
    val source: String,
    val sampleCount: Int,
    val firstObservedAt: Long,
    val lastObservedAt: Long,
    val medianIntervalMillis: Long,
    val intervalVariation: Double,
    val confidence: Double,
    val purposeHypothesis: String,
    val recurrenceDescription: String,
    val contextDescription: String = "",
    val contextPackage: String = "",
    val intervalCoverage: Double = 1.0
)

class HabitDiscoveryEngine {
    fun discover(
        events: List<DeviceEvent>,
        minimumSamples: Int = DEFAULT_MINIMUM_SAMPLES,
        minimumIntervalMillis: Long = MIN_INTERVAL_MILLIS,
        maximumIntervalMillis: Long = MAX_INTERVAL_MILLIS
    ): List<HabitHypothesis> {
        require(minimumSamples >= 3)
        require(minimumIntervalMillis > 0)
        require(maximumIntervalMillis >= minimumIntervalMillis)

        return events.asSequence()
            .filter { it.type.isNotBlank() && it.source.isNotBlank() && it.timestamp > 0L }
            .groupBy { Triple(normalize(it.type), normalize(it.source), contextKey(it)) }
            .mapNotNull { (key, group) ->
                val ordered = group.distinctBy { it.id }.sortedBy { it.timestamp }
                if (ordered.size < minimumSamples) return@mapNotNull null

                val intervals = ordered.zipWithNext { a, b -> b.timestamp - a.timestamp }
                    .filter { it in minimumIntervalMillis..maximumIntervalMillis }
                if (intervals.size < minimumSamples - 1) return@mapNotNull null

                val sortedIntervals = intervals.sorted()
                val intervalMedian = median(sortedIntervals)
                if (intervalMedian <= 0L) return@mapNotNull null

                val absoluteDeviations = sortedIntervals.map { abs(it - intervalMedian) }.sorted()
                val medianAbsoluteDeviation = median(absoluteDeviations)
                val variation = (medianAbsoluteDeviation.toDouble() / intervalMedian.toDouble()).coerceIn(0.0, 10.0)
                val regularity = (1.0 / (1.0 + variation)).coerceIn(0.0, 1.0)
                val intervalCoverage = intervals.size.toDouble() / (ordered.size - 1).coerceAtLeast(1)
                val sampleStrength = ((intervals.size + 1).toDouble() / (intervals.size + 4.0)).coerceIn(0.0, 0.9)
                val confidence = ((0.65 * sampleStrength + 0.35 * regularity) * intervalCoverage).coerceIn(0.0, 0.85)

                HabitHypothesis(
                    id = "${key.first}|${key.second}|${key.third}".hashCode().toUInt().toString(16),
                    eventType = ordered.first().type,
                    source = ordered.first().source,
                    sampleCount = ordered.size,
                    firstObservedAt = ordered.first().timestamp,
                    lastObservedAt = ordered.last().timestamp,
                    medianIntervalMillis = intervalMedian,
                    intervalVariation = variation,
                    confidence = confidence,
                    purposeHypothesis = inferPurpose(ordered.first().type),
                    recurrenceDescription = describeInterval(intervalMedian),
                    contextDescription = describeContext(ordered.first()),
                    contextPackage = attribute(ordered.first(), "package"),
                    intervalCoverage = intervalCoverage
                )
            }
            .sortedWith(compareByDescending<HabitHypothesis> { it.confidence }.thenByDescending { it.sampleCount })
            .toList()
    }

    private fun normalize(value: String): String = value.trim().lowercase()

    private fun contextKey(event: DeviceEvent): String {
        val fields = event.attributes.split(';').mapNotNull { item ->
            val separator = item.indexOf('=')
            if (separator <= 0) null else item.substring(0, separator).trim().lowercase() to
                item.substring(separator + 1).trim().lowercase()
        }.toMap()
        val relevantKeys = if (event.type == "APP_FOREGROUND") listOf("package") else listOf("package", "class", "viewid")
        return relevantKeys.mapNotNull { key ->
            fields[key]?.takeIf { it.isNotBlank() }?.let { "$key=$it" }
        }.joinToString("|")
    }

    private fun attribute(event: DeviceEvent, key: String): String =
        event.attributes.split(';').mapNotNull { item ->
            val separator = item.indexOf('=')
            if (separator <= 0) null else item.substring(0, separator).trim().lowercase() to
                item.substring(separator + 1).trim()
        }.toMap()[key].orEmpty()

    private fun describeContext(event: DeviceEvent): String {
        val fields = event.attributes.split(';').mapNotNull { item ->
            val separator = item.indexOf('=')
            if (separator <= 0) null else item.substring(0, separator).trim().lowercase() to
                item.substring(separator + 1).trim()
        }.toMap()
        val app = fields["package"]?.takeIf { it.isNotBlank() }?.substringAfterLast('.')
        val control = fields["class"]?.substringAfterLast('.')?.takeIf { it.isNotBlank() }
        val view = fields["viewId"]?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        return listOfNotNull(app, control, view).joinToString(" · ")
    }

    private fun median(values: List<Long>): Long {
        val middle = values.size / 2
        return if (values.size % 2 == 1) values[middle]
        else values[middle - 1] / 2L + values[middle] / 2L +
            (values[middle - 1] % 2L + values[middle] % 2L) / 2L
    }

    private fun inferPurpose(type: String): String = when (type.uppercase()) {
        "NETWORK_AVAILABLE", "NETWORK_LOST", "WIFI_CONNECTED", "WIFI_DISCONNECTED" ->
            "Possible network-management routine. The signal does not reveal the user's exact intent."
        "POWER_CONNECTED", "POWER_DISCONNECTED", "CHARGING", "NOT_CHARGING" ->
            "Possible charging-related routine. The signal does not establish what action should follow."
        "SCREEN_ON", "SCREEN_OFF" ->
            "Possible device-use rhythm. Screen activity alone does not establish a task."
        "APP_FOREGROUND", "APP_OPEN" ->
            "Possible repeated app-use habit. App activity alone does not establish the user's purpose."
        else -> "Purpose is unknown; more independent context is needed before proposing an action."
    }

    private fun describeInterval(milliseconds: Long): String {
        val minutes = milliseconds / 60_000L
        return when {
            minutes < 60L -> "About $minutes minutes between observations"
            minutes < 1_440L -> "About ${minutes / 60L} hours between observations"
            else -> "About ${minutes / 1_440L} days between observations"
        }
    }

    companion object {
        const val DEFAULT_MINIMUM_SAMPLES = 3
        const val MIN_INTERVAL_MILLIS = 5 * 60 * 1000L
        const val MAX_INTERVAL_MILLIS = 30L * 24L * 60L * 60L * 1000L
    }
}
