package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskSessionAnalyzerTest {
    private val analyzer = TaskSessionAnalyzer()

    private fun event(
        id: String,
        type: String,
        timestamp: Long,
        source: String = "AndroidSystemBroadcast",
        attributes: String = ""
    ) = DeviceEvent(id, type, source, timestamp, type, attributes)

    @Test fun groupsNearbySignalsIntoOneSession() {
        val sessions = analyzer.analyse(listOf(
            event("1", "SCREEN_ON", 1_000L),
            event("2", "NETWORK_AVAILABLE", 20_000L, "ConnectivityManager"),
            event("3", "POWER_CONNECTED", 40_000L)
        ))
        assertEquals(1, sessions.size)
        assertEquals(3, sessions.single().events.size)
        assertEquals(39_000L, sessions.single().durationMillis)
    }

    @Test fun splitsSessionsOnlyWhenIdleGapExceedsBoundary() {
        val gap = TaskSessionAnalyzer.DEFAULT_MAXIMUM_IDLE_GAP_MILLIS
        val sessions = analyzer.analyse(listOf(
            event("1", "SCREEN_ON", 1_000L),
            event("2", "SCREEN_OFF", 1_000L + gap),
            event("3", "SCREEN_ON", 2_000L + gap * 2),
            event("4", "SCREEN_OFF", 3_000L + gap * 2)
        ))
        assertEquals(2, sessions.size)
        assertEquals(2, sessions.first().events.size)
    }

    @Test fun ignoresInvalidAndNonSignalEvents() {
        val sessions = analyzer.analyse(listOf(
            event("bad", "SCREEN_ON", 0L),
            event("noise", "OBSERVER_STARTED", 2_000L),
            event("good", "SCREEN_ON", 3_000L),
            event("good2", "SCREEN_OFF", 4_000L)
        ))
        assertEquals(1, sessions.size)
        assertEquals(2, sessions.single().events.size)
    }

    @Test fun fingerprintUsesOnlyAllowlistedAndValidatedAttributes() {
        val sessions = analyzer.analyse(listOf(
            event("1", "BATTERY_STATE", 1_000L, attributes = "percent=15;plugged=false;secret=private"),
            event("2", "NETWORK_CAPABILITIES", 2_000L, "ConnectivityManager", "wifi=true;validated=true")
        ))
        val fingerprint = sessions.single().contextFingerprint
        assertTrue(fingerprint.contains("battery=low"))
        assertTrue(fingerprint.contains("plugged=false"))
        assertTrue(fingerprint.contains("wifi=true"))
        assertTrue(fingerprint.contains("validated=true"))
        assertTrue(!fingerprint.contains("private"))
    }

    @Test fun fingerprintRecognizesCanonicalPackageNameAttribute() {
        val sessions = analyzer.analyse(listOf(
            event("1", "APP_FOREGROUND", 1_000L, "UsageStatsManager", "packageName=com.example.work"),
            event("2", "APP_BACKGROUND", 2_000L, "UsageStatsManager", "packageName=com.example.work")
        ))
        assertEquals(1, sessions.size)
        assertTrue(sessions.single().contextFingerprint.contains("app=com.example.work"))
    }

    @Test fun sortsOutOfOrderInputBeforeGrouping() {
        val sessions = analyzer.analyse(listOf(
            event("2", "SCREEN_OFF", 2_000L),
            event("1", "SCREEN_ON", 1_000L)
        ))
        assertEquals(1, sessions.size)
        assertEquals(1_000L, sessions.single().startTimestamp)
        assertEquals(2_000L, sessions.single().endTimestamp)
    }

    @Test fun capsMaximumSessionDurationEvenWhenEventsStayClose() {
        val sessions = analyzer.analyse(
            listOf(
                event("1", "SCREEN_ON", 1_000L),
                event("2", "SCREEN_OFF", 20_000L),
                event("3", "SCREEN_ON", 40_000L),
                event("4", "SCREEN_OFF", 60_000L),
                event("5", "SCREEN_ON", 80_000L)
            ),
            maximumSessionDurationMillis = 30_000L
        )
        assertEquals(2, sessions.size)
        assertTrue(sessions.all { it.durationMillis <= 30_000L })
    }

    @Test fun rejectsInvalidMaximumSessionDuration() {
        assertTrue(runCatching { analyzer.analyse(emptyList(), maximumSessionDurationMillis = 0L) }.isFailure)
    }

    @Test fun includesOnlyExplicitlyCapturedUiMetadataInTaskSessions() {
        val sessions = analyzer.analyse(listOf(
            event("1", "UI_NODE_CLICKED", 1_000L, "AutomateThisAccessibility", "packageName=com.example.app;viewId=com.example.app:id/open"),
            event("2", "UI_NODE_SCROLLED", 2_000L, "AutomateThisAccessibility", "packageName=com.example.app;viewId=com.example.app:id/list;direction=DOWN")
        ))
        assertEquals(1, sessions.size)
        assertEquals(listOf("UI_NODE_CLICKED", "UI_NODE_SCROLLED"), sessions.single().eventTypes)
        assertTrue(sessions.single().contextFingerprint.contains("app=com.example.app"))
    }

    @Test fun omitsSingleSignalFragmentsByDefault() {
        assertTrue(analyzer.analyse(listOf(event("1", "SCREEN_ON", 1_000L))).isEmpty())
    }

    @Test fun preservesRepeatedEventCyclesInTaskSequence() {
        val sessions = analyzer.analyse(listOf(
            event("1", "SCREEN_ON", 1_000L),
            event("2", "SCREEN_OFF", 2_000L),
            event("3", "SCREEN_ON", 3_000L)
        ))
        assertEquals(listOf("SCREEN_ON", "SCREEN_OFF", "SCREEN_ON"), sessions.single().eventTypes)
    }

    @Test fun enforcesInputBounds() {
        assertTrue(runCatching { analyzer.analyse(emptyList(), maximumIdleGapMillis = 0L) }.isFailure)
        assertTrue(runCatching { analyzer.analyse(emptyList(), minimumEvents = 0) }.isFailure)
    }
}
