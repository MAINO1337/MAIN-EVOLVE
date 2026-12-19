package com.maino.evolve.engine

import java.util.Calendar
import java.util.TimeZone

/**
 * Adapted from NexFlow's Apache-2.0 TimeTriggerScheduler.computeNextFireTime.
 * Calculates the next local-time occurrence for DAILY, WEEKDAYS, WEEKENDS, CUSTOM and ONCE.
 */
object NexFlowTimeTriggerCalculator {
    fun computeNextFireTime(
        config: Map<String, String>,
        fromMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        val repeatMode = config["repeat"] ?: "DAILY"
        if (repeatMode == "ONCE") {
            val onceAt = config["once_at"]?.toLongOrNull() ?: return null
            return onceAt.takeIf { it > fromMillis }
        }
        if (repeatMode !in setOf("DAILY", "WEEKDAYS", "WEEKENDS", "CUSTOM")) return null

        val parts = (config["time"] ?: return null).split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val customDays = config["days"]?.split(",")?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
        if (repeatMode == "CUSTOM" && customDays.isEmpty()) return null

        val calendar = Calendar.getInstance(timeZone).apply {
            timeInMillis = fromMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= fromMillis) calendar.add(Calendar.DAY_OF_YEAR, 1)

        for (offset in 0..7) {
            if (dayMatches(repeatMode, customDays, calendar.get(Calendar.DAY_OF_WEEK))) {
                return calendar.timeInMillis
            }
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    private fun dayMatches(mode: String, customDays: List<String>, day: Int): Boolean = when (mode) {
        "WEEKDAYS" -> day in Calendar.MONDAY..Calendar.FRIDAY
        "WEEKENDS" -> day == Calendar.SATURDAY || day == Calendar.SUNDAY
        "CUSTOM" -> dayId(day) in customDays
        "DAILY" -> true
        else -> false
    }

    private fun dayId(day: Int): String = when (day) {
        Calendar.MONDAY -> "MON"
        Calendar.TUESDAY -> "TUE"
        Calendar.WEDNESDAY -> "WED"
        Calendar.THURSDAY -> "THU"
        Calendar.FRIDAY -> "FRI"
        Calendar.SATURDAY -> "SAT"
        else -> "SUN"
    }
}
