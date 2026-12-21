package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpportunityDraftValidatorTest {
    private val validator = OpportunityDraftValidator()

    @Test fun acceptsEditedSupportedDraft() {
        val result = validator.validate("Network recovery", "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND")
        assertTrue(result.isValid)
        assertEquals(4, result.normalizedSteps.size)
    }

    @Test fun rejectsUnsupportedTriggersAndExternalActions() {
        assertFalse(validator.validate("Unsafe", "TRIGGER:UNKNOWN\nCHECK_NETWORK\nEND").isValid)
        assertFalse(validator.validate("Unsafe", "TRIGGER:NETWORK_LOST\nSEND_MESSAGE\nEND").isValid)
    }

    @Test fun rejectsBlankOversizedAndUnterminatedDrafts() {
        assertFalse(validator.validate("", "TRIGGER:NETWORK_LOST\n\nEND").isValid)
        assertFalse(validator.validate("No terminator", "TRIGGER:NETWORK_LOST\nCHECK_NETWORK").isValid)
        assertFalse(validator.validate("Too long", "TRIGGER:NETWORK_LOST\n" + "X".repeat(257) + "\nEND").isValid)
    }

    @Test fun rejectsOversizedStepLists() {
        val steps = (listOf("TRIGGER:NETWORK_LOST") + List(32) { "CHECK_NETWORK" } + "END").joinToString("\n")
        assertFalse(validator.validate("Too many", steps).isValid)
    }
}
