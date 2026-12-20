package com.maino.evolve.learning

import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.learning.data.DeviceEventMapper
import com.maino.evolve.learning.domain.model.EventType
import org.junit.Assert.*
import org.junit.Test

class DeviceEventMapperTest {
    @Test fun mapsStructuredScreenSignalsWithoutSummaryText() {
        val source = DeviceEvent(
            id = "1",
            type = "SCREEN_ON",
            source = "AndroidSystemBroadcast",
            timestamp = 1_700_000_000_000L,
            summary = "This text must not enter learning",
            attributes = ""
        )
        val mapped = requireNotNull(DeviceEventMapper.map(source))
        assertEquals(EventType.SCREEN_ON, mapped.type)
        assertTrue(mapped.extras["signal_type"] == "SCREEN_ON")
        assertFalse(mapped.extras.values.any { it.contains("text must not enter") })
    }

    @Test fun mapsForegroundPackageTransitionsWithoutActivityContent() {
        val source = DeviceEvent("4", "APP_FOREGROUND", "UsageStatsManager", 1_700_000_000_000L, "generic", "package=com.example.mail")
        val mapped = requireNotNull(DeviceEventMapper.map(source))
        assertEquals(EventType.APP_FOREGROUND, mapped.type)
        assertEquals("com.example.mail", mapped.packageName)
        assertTrue(mapped.className == null)
    }

    @Test fun mapsSafeClickMetadataWithoutCapturingViewText() {
        val source = DeviceEvent(
            id = "5",
            type = "UI_CLICK",
            source = "AccessibilityService",
            timestamp = 1_700_000_000_000L,
            summary = "A non-sensitive UI control was activated.",
            attributes = "package=com.example.mail;view_id=com.example.mail:id/compose"
        )
        val mapped = requireNotNull(DeviceEventMapper.map(source))
        assertEquals(EventType.UI_CLICK, mapped.type)
        assertEquals("com.example.mail", mapped.packageName)
        assertEquals("com.example.mail:id/compose", mapped.viewIdResourceName)
        assertTrue(mapped.extras.values.none { it.contains("compose") })
    }

    @Test fun rejectsSensitivePackagesAndViewIdentifiersBeforeLearning() {
        val bankEvent = DeviceEvent(
            id = "6",
            type = "APP_FOREGROUND",
            source = "UsageStatsManager",
            timestamp = 1_700_000_000_000L,
            summary = "App opened",
            attributes = "package=com.example.wallet"
        )
        assertNull(DeviceEventMapper.map(bankEvent))

        val passwordClick = DeviceEvent(
            id = "7",
            type = "UI_CLICK",
            source = "AccessibilityService",
            timestamp = 1_700_000_000_000L,
            summary = "A control was activated.",
            attributes = "package=com.example.mail;view_id=com.example.mail:id/password"
        )
        assertNull(DeviceEventMapper.map(passwordClick))
    }

    @Test fun rejectsUnrecognisedEventsAndFiltersAttributes() {
        val ignored = DeviceEvent("2", "OBSERVER_STARTED", "service", 1L, "summary", "token=secret")
        assertNull(DeviceEventMapper.map(ignored))

        val battery = DeviceEvent("3", "BATTERY_STATE", "service", 1L, "Battery=50%", "percent=50;private=message;plugged=true")
        val mapped = requireNotNull(DeviceEventMapper.map(battery))
        assertEquals("50", mapped.extras["percent"])
        assertEquals("true", mapped.extras["plugged"])
        assertFalse(mapped.extras.containsKey("private"))
    }
}
