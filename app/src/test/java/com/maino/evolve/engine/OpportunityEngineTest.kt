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
        assertEquals(PatternConfidenceLevel.MEDIUM, opportunity.confidenceLevel)
        assertEquals("3 matching transitions out of 3 valid adjacent transitions.", opportunity.evidenceSummary)
    }

    @Test fun ignoresUnsupportedTriggers() {
        val pattern = PatternSequence("APP_OPEN", "UNKNOWN_ACTION", 5, 0.8)
        assertTrue(OpportunityEngine().suggest(listOf(pattern)).isEmpty())
    }
}
