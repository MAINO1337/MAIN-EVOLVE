package com.maino.evolve.engine

import com.maino.evolve.automation.*
import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class ApprovedTriggerMatcherTest {
    private fun event(type: String, attributes: String = "", source: String = "observer") =
        DeviceEvent("event-1", type, source, 1234L, "sanitised", attributes)

    @Test fun matchesGenericEventTypeAndSource() {
        val trigger = AutomationNode(
            id = "t", type = AutomationBlockType.TRIGGER,
            config = mapOf("eventType" to "NETWORK_AVAILABLE", "source" to "ConnectivityManager")
        )
        val flow = AutomationFlow(name = "Network", nodes = listOf(trigger))
        assertEquals(1, ApprovedTriggerMatcher().match(
            flow, event("NETWORK_AVAILABLE", source = "ConnectivityManager")
        ).size)
        assertTrue(ApprovedTriggerMatcher().match(
            flow, event("NETWORK_AVAILABLE", source = "Accessibility")
        ).isEmpty())
    }

    @Test fun appForegroundRequiresExactObservedPackage() {
        val trigger = AutomationNode(
            id = "app", type = AutomationBlockType.APP_FOREGROUND,
            config = mapOf("packageName" to "com.example.alpha")
        )
        val flow = AutomationFlow(name = "App", nodes = listOf(trigger))
        val matcher = ApprovedTriggerMatcher()
        assertEquals(1, matcher.match(flow, event("APP_FOREGROUND", "package=com.example.alpha")).size)
        assertTrue(matcher.match(flow, event("APP_FOREGROUND", "package=com.example.beta")).isEmpty())
    }

    @Test fun wifiTriggerMatchesOnlyItsOwnEvent() {
        val flow = AutomationFlow(
            name = "Wi-Fi", nodes = listOf(AutomationNode(type = AutomationBlockType.WIFI_CONNECTED))
        )
        val matcher = ApprovedTriggerMatcher()
        assertEquals(1, matcher.match(flow, event("WIFI_CONNECTED")).size)
        assertTrue(matcher.match(flow, event("WIFI_DISCONNECTED")).isEmpty())
    }

    @Test fun screenStateTriggerMatchesConfiguredState() {
        val flow = AutomationFlow(
            name = "Screen", nodes = listOf(
                AutomationNode(type = AutomationBlockType.SCREEN_STATE, config = mapOf("state" to "ON"))
            )
        )
        val matcher = ApprovedTriggerMatcher()
        assertEquals(1, matcher.match(flow, event("SCREEN_ON")).size)
        assertTrue(matcher.match(flow, event("SCREEN_OFF")).isEmpty())
    }
}
