package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class OpportunityEngineTest {
    @Test fun createsSafeDraftFromKnownTrigger() {
        val pattern = PatternSequence("NETWORK_AVAILABLE", "NETWORK_LOST", 3, 0.75)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("NETWORK_LOST", opportunity.trigger)
        assertEquals("TRIGGER:NETWORK_LOST", opportunity.steps.first())
        assertEquals("END", opportunity.steps.last())
        assertFalse(opportunity.steps.any { it.startsWith("EXTERNAL:") })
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
                "packageName=com.example.work;eventType=ACTIVITY_RESUMED")
        )
        val opportunity = OpportunityEngine().suggest(listOf(pattern), events).single()
        assertEquals("Use app com.example.work", opportunity.name)
        assertTrue(opportunity.rationale.contains("task purpose is not inferred"))
    }

}
