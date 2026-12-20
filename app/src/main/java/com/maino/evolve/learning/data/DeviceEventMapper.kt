package com.maino.evolve.learning.data

import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.learning.domain.model.ActivityEvent
import com.maino.evolve.learning.domain.model.EventType
import com.maino.evolve.learning.filter.SensitiveDataFilter
import java.time.Instant

/**
 * Maps only structured, app-generated device signals into the learning domain.
 * Human-readable summaries are deliberately never ingested.
 */
object DeviceEventMapper {
    private val allowedAttributeKeys = setOf("wifi", "validated", "percent", "plugged", "package", "view_id")

    fun map(event: DeviceEvent): ActivityEvent? {
        val type = when (event.type) {
            "SCREEN_ON" -> EventType.SCREEN_ON
            "SCREEN_OFF" -> EventType.SCREEN_OFF
            "APP_FOREGROUND" -> EventType.APP_FOREGROUND
            "APP_BACKGROUND" -> EventType.APP_BACKGROUND
            "UI_CLICK" -> EventType.UI_CLICK
            "BATTERY_STATE" -> EventType.BATTERY_LEVEL
            "NETWORK_AVAILABLE", "NETWORK_LOST", "NETWORK_CAPABILITIES" -> EventType.CONNECTIVITY_CHANGE
            "POWER_CONNECTED", "POWER_DISCONNECTED" -> EventType.CUSTOM
            else -> return null
        }
        val attributes = event.attributes.split(';').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) null
            else part.substring(0, separator).trim().lowercase() to part.substring(separator + 1).trim().take(64)
        }.filter { it.first in allowedAttributeKeys }.toMap()

        val safeExtras = buildMap {
            put("signal_type", event.type)
            attributes.filterKeys { it != "package" && it != "view_id" }.forEach { (key, value) -> put(key, value) }
        }
        val mapped = ActivityEvent(
            timestamp = Instant.ofEpochMilli(event.timestamp),
            type = type,
            packageName = attributes["package"],
            viewIdResourceName = attributes["view_id"],
            extras = safeExtras
        )
        // Apply the central privacy policy before any miner can see this event.
        return SensitiveDataFilter.sanitise(mapped)
    }
}
