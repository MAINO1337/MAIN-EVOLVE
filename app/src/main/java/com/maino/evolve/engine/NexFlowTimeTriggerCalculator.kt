package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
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
        val repeatMode = (config["repeat"] ?: "DAILY").uppercase()
        if (repeatMode == "ONCE") {
            val onceAt = config["once_at"]?.toLongOrNull() ?: return null
            return onceAt.takeIf { it > fromMillis }
        }
        if (repeatMode !in setOf("DAILY", "WEEKDAYS", "WEEKENDS", "CUSTOM")) return null

        val parts = (config["time"] ?: return null).split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val customDays = config["days"]?.split(",")?.map { it.trim().uppercase() }?.filter(String::isNotEmpty).orEmpty()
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

    /**
     * NexFlow's OnceTrigger stamps a one-shot schedule when the user confirms it.
     * EVOLVE stores that timestamp in the approved graph so it cannot re-arm after firing.
     */
    fun stampOnceTriggers(
        flow: AutomationFlow,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): AutomationFlow {
        var changed = false
        val nodes = flow.nodes.map { node ->
            if (node.type != AutomationBlockType.TIME_OF_DAY) return@map node
            val repeatMode = (node.config["repeat"] ?: "DAILY").uppercase()
            val nextConfig = if (repeatMode == "ONCE") {
                val next = computeNextFireTime(
                    node.config - "once_at" + ("repeat" to "DAILY"),
                    nowMillis,
                    timeZone
                )
                if (next == null) node.config - "once_at" else node.config + ("once_at" to next.toString())
            } else {
                node.config - "once_at"
            }
            if (nextConfig == node.config) node else {
                changed = true
                node.copy(config = nextConfig)
            }
        }
        return if (changed) flow.copy(nodes = nodes) else flow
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
