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

/** Bounded temporal grouping, not proof of user intent or task purpose. */
class TaskSessionAnalyzer {
    fun analyse(
        events: List<DeviceEvent>,
        maximumIdleGapMillis: Long = DEFAULT_MAXIMUM_IDLE_GAP_MILLIS,
        minimumEvents: Int = 2,
        maximumSessionDurationMillis: Long = DEFAULT_MAXIMUM_SESSION_DURATION_MILLIS
    ): List<TaskSession> {
        require(maximumIdleGapMillis > 0L) { "maximumIdleGapMillis must be positive." }
        require(minimumEvents >= 1) { "minimumEvents must be at least one." }
        require(maximumSessionDurationMillis > 0L) { "maximumSessionDurationMillis must be positive." }

        val ordered = events
            .filter { it.timestamp > 0L && it.type in RELEVANT_EVENT_TYPES }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }.thenBy { it.id })
        if (ordered.isEmpty()) return emptyList()

        val groups = mutableListOf<MutableList<DeviceEvent>>()
        var current = mutableListOf<DeviceEvent>()
        for (event in ordered) {
            val first = current.firstOrNull()
            val previous = current.lastOrNull()
            val idleGapExceeded = previous != null &&
                event.timestamp - previous.timestamp > maximumIdleGapMillis
            val durationExceeded = first != null &&
                event.timestamp - first.timestamp > maximumSessionDurationMillis
            if (idleGapExceeded || durationExceeded) {
                groups += current
                current = mutableListOf()
            }
            current += event
        }
        if (current.isNotEmpty()) groups += current

        return groups.filter { it.size >= minimumEvents }.map { group ->
            TaskSession(
                startTimestamp = group.first().timestamp,
                endTimestamp = group.last().timestamp,
                events = group.toList(),
                eventTypes = group.map { it.type }.fold(mutableListOf<String>()) { sequence, type ->
                    if (sequence.lastOrNull() != type) sequence += type
                    sequence
                },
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
                    "package", "packagename" -> if (value.matches(Regex("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+"))) facts += "app=$value"
                }
            }
        }
        return facts.joinToString("|")
    }

    companion object {
        const val DEFAULT_MAXIMUM_IDLE_GAP_MILLIS = 15L * 60L * 1000L
        const val DEFAULT_MAXIMUM_SESSION_DURATION_MILLIS = 60L * 60L * 1000L
        private val RELEVANT_EVENT_TYPES = setOf(
            "NETWORK_AVAILABLE", "NETWORK_LOST", "NETWORK_CAPABILITIES",
            "BATTERY_STATE", "POWER_CONNECTED", "POWER_DISCONNECTED",
            "SCREEN_ON", "SCREEN_OFF", "APP_FOREGROUND", "APP_BACKGROUND",
            "UI_NODE_CLICKED", "UI_NODE_FOCUSED", "UI_NODE_SCROLLED",
            "UI_NODE_SELECTED", "UI_WINDOW_CHANGED"
        )
    }
}
