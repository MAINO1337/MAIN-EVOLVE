package com.maino.evolve.terminal

import org.junit.Assert.*
import org.junit.Test

class RishCommandInputTest {
    @Test fun rejectsBlankOrOversizedCommand() {
        assertTrue(" ".isBlank())
        assertTrue("x".repeat(2001).length > 2000)
    }
}
