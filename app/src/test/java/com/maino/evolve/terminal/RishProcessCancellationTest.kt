package com.maino.evolve.terminal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

class RishProcessCancellationTest {
    @Test fun cancellingWaitDestroysChildProcessAndPropagatesCancellation() = runBlocking {
        val process = BlockingProcess()
        val job = launch(Dispatchers.Default) {
            awaitRishProcess(process, 30_000L)
        }

        assertTrue(process.waitStarted.await(2, TimeUnit.SECONDS))
        withTimeout(5_000L) { job.cancelAndJoin() }

        assertTrue("Child process must be forcibly destroyed on cancellation.", process.wasForciblyDestroyed)
        assertTrue("Cancellation must remain visible to the caller.", job.isCancelled)
    }

    private class BlockingProcess : Process() {
        private val completed = CountDownLatch(1)
        val waitStarted = CountDownLatch(1)
        @Volatile var wasForciblyDestroyed = false
            private set

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            waitStarted.countDown()
            return completed.await(timeout, unit)
        }

        override fun waitFor(): Int {
            completed.await()
            return 0
        }

        override fun exitValue(): Int {
            if (completed.count != 0L) throw IllegalThreadStateException("Process is still running.")
            return 0
        }

        override fun destroy() {
            completed.countDown()
        }

        override fun destroyForcibly(): Process {
            wasForciblyDestroyed = true
            completed.countDown()
            return this
        }

        override fun isAlive(): Boolean = completed.count != 0L
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
    }
}
