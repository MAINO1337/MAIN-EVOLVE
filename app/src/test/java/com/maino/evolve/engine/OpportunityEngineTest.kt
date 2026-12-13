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

    @Test fun createsAppContextDraftFromObservedForegroundPattern() {
        val pattern = PatternSequence("APP_FOREGROUND", "APP_FOREGROUND", 4, 0.7)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("APP_FOREGROUND", opportunity.trigger)
        assertTrue(opportunity.steps.contains("CHECK_APP_CONTEXT"))
        assertFalse(opportunity.steps.any { it.startsWith("EXTERNAL:") })
    }

    @Test fun ignoresUnsupportedTriggers() {
        val pattern = PatternSequence("APP_OPEN", "UNKNOWN_ACTION", 5, 0.8)
        assertTrue(OpportunityEngine().suggest(listOf(pattern)).isEmpty())
    }
}
