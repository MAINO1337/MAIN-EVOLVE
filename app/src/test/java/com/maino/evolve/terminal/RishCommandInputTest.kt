package com.maino.evolve.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RishCommandInputTest {
    @Test fun acceptsNonBlankCommandsWithinTheExecutionLimit() {
        assertTrue(RishCommandInputPolicy.isValid("id"))
        assertTrue(RishCommandInputPolicy.isValid("x".repeat(2_000)))
    }

    @Test fun rejectsBlankAndOversizedCommands() {
        assertFalse(RishCommandInputPolicy.isValid(""))
        assertFalse(RishCommandInputPolicy.isValid("   "))
        assertFalse(RishCommandInputPolicy.isValid("x".repeat(2_001)))
    }
}
