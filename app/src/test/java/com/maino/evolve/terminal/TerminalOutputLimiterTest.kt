package com.maino.evolve.terminal

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalOutputLimiterTest {
    @Test fun keepsOutputWithinConfiguredLimit() {
        val output = TerminalOutputLimiter.read(ByteArrayInputStream("abcdefghij".toByteArray()), 5)
        assertEquals("abcde\\n[output truncated]", output)
    }
    @Test fun preservesShortOutput() {
        val output = TerminalOutputLimiter.read(ByteArrayInputStream("status ok".toByteArray()), 20)
        assertEquals("status ok", output)
    }
    @Test fun drainsInputAfterOutputLimit() {
        val input = ByteArrayInputStream("x".repeat(20_000).toByteArray())
        val output = TerminalOutputLimiter.read(input, 100)
        assertTrue(output.startsWith("x".repeat(100)))
        assertTrue(output.endsWith("[output truncated]"))
        assertEquals(-1, input.read())
    }
}
