package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import java.util.Calendar
import java.util.Locale

data class TriggerTimingSuggestion(
    val eventType: String,
    val observations: Int,
    val confidence: Double,
    val description: String
)

/**
 * Infers a conservative local-time hint from repeated event timestamps.
 * This is descriptive evidence only; it does not create a schedule.
 */
class TriggerTimingPredictor {
    fun suggest(events: List<DeviceEvent>, minimumObservations: Int = 3): List<TriggerTimingSuggestion> {
        require(minimumObservations >= 3) { "At least three observations are required." }
        return events.asSequence()
            .filter { it.timestamp > 0L && it.type.isNotBlank() && !TaskCaptureWindowSelector.isControlEvent(it.type) }
            .groupBy { it.type }
            .mapNotNull { (type, matching) ->
                val timestamps = matching.map { it.timestamp }.distinct()
                if (timestamps.size < minimumObservations) return@mapNotNull null
                val hours = timestamps.map { timestamp ->
                    Calendar.getInstance().apply { timeInMillis = timestamp }.get(Calendar.HOUR_OF_DAY)
                }
                val days = timestamps.map { timestamp ->
                    Calendar.getInstance().apply { timeInMillis = timestamp }.get(Calendar.DAY_OF_WEEK)
                }
                val hourMode = hours.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return@mapNotNull null
                val dayMode = days.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return@mapNotNull null
                val hourRatio = hourMode.value.toDouble() / timestamps.size
                val dayRatio = dayMode.value.toDouble() / timestamps.size
                val stableHour = hourRatio >= STABILITY_THRESHOLD
                val stableDay = dayRatio >= STABILITY_THRESHOLD
                if (!stableHour && !stableDay) return@mapNotNull null
                val dayName = Calendar.getInstance().getDisplayName(
                    Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()
                ).orEmpty()
                val calendar = Calendar.getInstance().apply {
                    set(Calendar.DAY_OF_WEEK, dayMode.key)
                }
                val localDay = calendar.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault())
                    ?: dayName
                val time = String.format(Locale.getDefault(), "%02d:00", hourMode.key)
                val description = when {
                    stableHour && stableDay -> "Usually $localDay around $time"
                    stableHour -> "Usually around $time"
                    else -> "Usually on $localDay"
                }
                TriggerTimingSuggestion(
                    eventType = type,
                    observations = timestamps.size,
                    confidence = maxOf(hourRatio.takeIf { stableHour } ?: 0.0, dayRatio.takeIf { stableDay } ?: 0.0) *
                        (timestamps.size.toDouble() / (timestamps.size + 2.0)).coerceAtMost(0.9),
                    description = description
                )
            }
            .sortedWith(compareByDescending<TriggerTimingSuggestion> { it.confidence }
                .thenByDescending { it.observations }
                .thenBy { it.eventType })
    }

    companion object {
        const val STABILITY_THRESHOLD = 0.6
    }
}
