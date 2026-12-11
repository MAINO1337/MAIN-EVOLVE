package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class TaskSession(
    val startTimestamp: Long,
    val endTimestamp: Long,
    val events: List<DeviceEvent>,
    val eventTypes: List<String>,
    val contextFingerprint: String
) {
    val durationMillis: Long get() = (endTimestamp - startTimestamp).coerceAtLeast(0L)
}

/**
 * Reconstructs short activity sessions from locally recorded signals.
 * This is temporal grouping, not proof of user intent or a claim that every
 * grouped event belongs to one human task.
 */
class TaskSessionAnalyzer {
    fun analyse(
        events: List<DeviceEvent>,
        maximumIdleGapMillis: Long = DEFAULT_MAXIMUM_IDLE_GAP_MILLIS,
        minimumEvents: Int = 2
    ): List<TaskSession> {
        require(maximumIdleGapMillis > 0L) { "maximumIdleGapMillis must be positive." }
        require(minimumEvents >= 1) { "minimumEvents must be at least one." }

        val ordered = events
            .filter { it.timestamp > 0L && it.type in RELEVANT_EVENT_TYPES }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }.thenBy { it.id })

        if (ordered.isEmpty()) return emptyList()

        val groups = mutableListOf<MutableList<DeviceEvent>>()
        var current = mutableListOf<DeviceEvent>()
        for (event in ordered) {
            val previous = current.lastOrNull()
            if (previous != null && event.timestamp - previous.timestamp > maximumIdleGapMillis) {
                groups += current
                current = mutableListOf()
            }
            current += event
        }
        if (current.isNotEmpty()) groups += current

        return groups
            .filter { it.size >= minimumEvents }
            .map { group ->
                TaskSession(
                    startTimestamp = group.first().timestamp,
                    endTimestamp = group.last().timestamp,
                    events = group.toList(),
                    eventTypes = group.map { it.type }.distinct(),
                    contextFingerprint = fingerprint(group)
                )
            }
    }

    private fun fingerprint(events: List<DeviceEvent>): String {
        val facts = sortedSetOf<String>()
        events.forEach { event ->
            if (event.source.isNotBlank()) facts += "source=${event.source}"
            event.attributes.split(';').forEach attributeLoop@ { raw ->
                val parts = raw.trim().split('=', limit = 2)
                if (parts.size != 2) return@attributeLoop
                val key = parts[0].trim().lowercase()
                val value = parts[1].trim().lowercase()
                when (key) {
                    "wifi", "validated", "plugged" ->
                        if (value == "true" || value == "false") facts += "$key=$value"
                    "percent" -> value.toIntOrNull()?.takeIf { it in 0..100 }?.let {
                        val band = when { it < 20 -> "low"; it < 80 -> "medium"; else -> "high" }
                        facts += "battery=$band"
                    }
                }
            }
        }
        return facts.joinToString("|")
    }

    companion object {
        const val DEFAULT_MAXIMUM_IDLE_GAP_MILLIS = 15L * 60L * 1000L
        private val RELEVANT_EVENT_TYPES = setOf(
            "NETWORK_AVAILABLE", "NETWORK_LOST", "NETWORK_CAPABILITIES",
            "BATTERY_STATE", "POWER_CONNECTED", "POWER_DISCONNECTED",
            "SCREEN_ON", "SCREEN_OFF"
        )
    }
}
