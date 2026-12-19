package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class OpportunityEngineTest {
    @Test fun createsSafeDraftFromKnownTrigger() {
        val pattern = PatternSequence("WIFI_CONNECTED", "WIFI_DISCONNECTED", 3, 0.75)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("WIFI_DISCONNECTED", opportunity.trigger)
        assertEquals("TRIGGER:WIFI_DISCONNECTED", opportunity.steps.first())
        assertEquals("END", opportunity.steps.last())
        assertFalse(opportunity.steps.any { it.startsWith("EXTERNAL:") })
    }

    @Test fun onlySuggestsTriggersThatHaveARealRouterPath() {
        val wifi = PatternSequence("WIFI_CONNECTED", "WIFI_DISCONNECTED", 4, 0.8)
        val genericNetwork = PatternSequence("NETWORK_AVAILABLE", "NETWORK_LOST", 4, 0.8)
        assertEquals("WIFI_DISCONNECTED", OpportunityEngine().suggest(listOf(wifi)).single().trigger)
        assertTrue(OpportunityEngine().suggest(listOf(genericNetwork)).isEmpty())
    }

    @Test fun rejectsNonFiniteOrOutOfRangeConfidence() {
        val invalid = listOf(
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, Double.NaN),
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, 1.1),
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, -0.1)
        )
        assertTrue(OpportunityEngine().suggest(invalid).isEmpty())
    }

    @Test fun ignoresUnsupportedTriggers() {
        val pattern = PatternSequence("APP_OPEN", "UNKNOWN_ACTION", 5, 0.8)
        assertTrue(OpportunityEngine().suggest(listOf(pattern)).isEmpty())
    }
    @Test fun usesAppForegroundAsTriggerForCapturedAppSession() {
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 1, 0.5)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("APP_FOREGROUND", opportunity.trigger)
        assertEquals("TRIGGER:APP_FOREGROUND", opportunity.steps.first())
        assertTrue(opportunity.steps.contains("CHECK_APP_CONTEXT"))
    }

    @Test fun namesAppUsageCandidateFromObservedPackageButDoesNotInventPurpose() {
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 1, 0.5)
        val events = listOf(
            com.maino.evolve.data.DeviceEvent("app", "APP_FOREGROUND", "UsageStats", 100L, "Foreground",
                "package=com.example.work;eventType=ACTIVITY_RESUMED")
        )
        val opportunity = OpportunityEngine().suggest(listOf(pattern), events).single()
        assertEquals("Use app com.example.work", opportunity.name)
        assertTrue(opportunity.rationale.contains("task purpose is not inferred"))
    }

}
