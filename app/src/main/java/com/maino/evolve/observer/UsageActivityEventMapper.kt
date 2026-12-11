package com.maino.evolve.observer

import android.app.usage.UsageEvents
import com.maino.evolve.data.DeviceEvent
import java.util.UUID

/** Converts only app-foreground metadata into a local signal. */
internal object UsageActivityEventMapper {
    fun map(packageName: String?, eventType: Int, timestamp: Long, ownPackageName: String): DeviceEvent? {
        if (eventType != UsageEvents.Event.ACTIVITY_RESUMED) return null
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() && it.length <= 255 } ?: return null
        if (pkg == ownPackageName || !pkg.matches(PACKAGE_PATTERN)) return null
        if (timestamp <= 0L) return null
        val stableId = UUID.nameUUIDFromBytes(
            "APP_FOREGROUND|$timestamp|$pkg".toByteArray(Charsets.UTF_8)
        ).toString()
        return DeviceEvent(
            id = stableId,
            type = "APP_FOREGROUND",
            source = "UsageStatsManager",
            timestamp = timestamp,
            summary = "App entered foreground: $pkg",
            attributes = "package=$pkg"
        )
    }

    private val PACKAGE_PATTERN = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")
}
