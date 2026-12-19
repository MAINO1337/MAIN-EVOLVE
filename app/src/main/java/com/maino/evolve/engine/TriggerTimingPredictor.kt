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
            .filter {
                it.timestamp > 0L &&
                    it.type in SUPPORTED_TIMING_EVENT_TYPES &&
                    !TaskCaptureWindowSelector.isControlEvent(it.type)
            }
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
                val joint = timestamps.map { timestamp ->
                    val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
                    calendar.get(Calendar.DAY_OF_WEEK) to calendar.get(Calendar.HOUR_OF_DAY)
                }
                val jointMode = joint.groupingBy { it }.eachCount().maxByOrNull { it.value }
                val jointRatio = (jointMode?.value ?: 0).toDouble() / timestamps.size
                val stableJoint = jointRatio >= STABILITY_THRESHOLD
                if (!stableHour && !stableDay) return@mapNotNull null
                val calendar = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, dayMode.key) }
                val localDay = calendar.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault())
                    ?: return@mapNotNull null
                val time = String.format(Locale.getDefault(), "%02d:00", hourMode.key)
                val describeBoth = stableJoint && stableHour && stableDay && jointMode != null &&
                    jointMode.key.first == dayMode.key && jointMode.key.second == hourMode.key
                val useHourOnly = stableHour && (!stableDay || hourRatio >= dayRatio)
                val description = when {
                    describeBoth -> "Usually $localDay around $time"
                    useHourOnly -> "Usually around $time"
                    else -> "Usually on $localDay"
                }
                val selectedRatio = when {
                    describeBoth -> jointRatio
                    useHourOnly -> hourRatio
                    else -> dayRatio
                }
                TriggerTimingSuggestion(
                    eventType = type,
                    observations = timestamps.size,
                    confidence = selectedRatio *
                        (timestamps.size.toDouble() / (timestamps.size + 2.0)).coerceAtMost(0.9),
                    description = description
                )
            }
            .sortedWith(compareByDescending<TriggerTimingSuggestion> { it.confidence }
                .thenByDescending { it.observations }
                .thenBy { it.eventType })
    }

    companion object {
        val SUPPORTED_TIMING_EVENT_TYPES = setOf(
            "WIFI_CONNECTED", "WIFI_DISCONNECTED", "POWER_CONNECTED",
            "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE", "APP_FOREGROUND"
        )
        const val STABILITY_THRESHOLD = 0.6
    }
}
