package com.maino.evolve.terminal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RishProcessBoundaryTest {
    @Test fun rejectsZeroAndNegativeTimeoutsBeforeWaiting() = runBlocking {
        for (timeout in listOf(0L, -1L, Long.MIN_VALUE)) {
            val process = RecordingProcess(completes = true)
            val error = try {
                awaitRishProcess(process, timeout)
                null
            } catch (expected: IllegalArgumentException) {
                expected
            }

            assertTrue("Timeout $timeout must be rejected.", error != null)
            assertEquals("Invalid timeout must not wait on the child.", 0, process.waitCalls)
        }
    }

    @Test fun reportsCompletionWhenChildFinishesWithinTimeout() = runBlocking {
        val process = RecordingProcess(completes = true)

        assertTrue(awaitRishProcess(process, 1L))
        assertEquals(1, process.waitCalls)
        assertEquals(1L, process.lastTimeoutMillis)
        assertFalse("A normally completed child must not be forcibly destroyed.", process.forciblyDestroyed)
    }

    @Test fun reportsTimeoutWithoutMisclassifyingItAsCompletion() = runBlocking {
        val process = RecordingProcess(completes = false)

        assertFalse(awaitRishProcess(process, 25L))
        assertEquals(1, process.waitCalls)
        assertEquals(25L, process.lastTimeoutMillis)
        assertFalse("The caller owns timeout cleanup; this helper only reports the timeout.", process.forciblyDestroyed)
    }

    private class RecordingProcess(private val completes: Boolean) : Process() {
        var waitCalls = 0
            private set
        var lastTimeoutMillis = -1L
            private set
        var forciblyDestroyed = false
            private set

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            waitCalls += 1
            lastTimeoutMillis = unit.toMillis(timeout)
            return completes
        }

        override fun waitFor(): Int = 0
        override fun exitValue(): Int = if (completes) 0 else throw IllegalThreadStateException("Process is still running.")
        override fun destroy() = Unit
        override fun destroyForcibly(): Process {
            forciblyDestroyed = true
            return this
        }
        override fun isAlive(): Boolean = !completes
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
    }
}
