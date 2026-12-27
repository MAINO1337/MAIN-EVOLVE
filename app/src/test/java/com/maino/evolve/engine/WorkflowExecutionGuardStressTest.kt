package com.maino.evolve.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic boundary and contention tests for the synchronized execution throttle. */
class WorkflowExecutionGuardStressTest {
    @Test
    fun sameWorkflowLimitIsEnforcedAtWindowBoundaryAndReleasedAfterExpiry() {
        val guard = WorkflowExecutionGuard(
            loopWindowMillis = 5_000L,
            maximumChainSize = 8,
            maximumSameWorkflowRuns = 2,
            historyLimit = 16
        )
        guard.recordExecution("wifi", 10_000L)
        guard.recordExecution("wifi", 10_100L)

        assertFalse(guard.canExecute("wifi", 0L, false, 15_000L).allowed)
        assertTrue(guard.canExecute("wifi", 0L, false, 15_101L).allowed)
    }

    @Test
    fun manualRunBypassesAutomaticLoopCapsButNotInvalidClock() {
        val guard = WorkflowExecutionGuard(maximumChainSize = 2)
        guard.recordExecution("one", 10_000L)
        guard.recordExecution("two", 10_001L)

        assertFalse(guard.canExecute("three", 0L, false, 10_002L).allowed)
        assertTrue(guard.canExecute("three", 0L, true, 10_002L).allowed)
        assertFalse(guard.canExecute("three", 0L, true, 9_999L).allowed)
    }

    @Test
    fun concurrentRecordsRemainConsistentAndEnforceTheRepeatLimit() {
        val workers = 12
        val tasks = 96
        val pool = Executors.newFixedThreadPool(workers)
        val ready = CountDownLatch(workers)
        val start = CountDownLatch(1)
        val guard = WorkflowExecutionGuard()
        try {
            val futures = (1..tasks).map {
                pool.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    guard.recordExecution("same-workflow", 50_000L)
                }
            }
            assertTrue("All workers should reach the start barrier.", ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }

            assertFalse(
                "Concurrent recording must not lose executions or bypass loop protection.",
                guard.canExecute("same-workflow", 0L, false, 50_000L).allowed
            )
        } finally {
            start.countDown()
            pool.shutdownNow()
            pool.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test
    fun resetClearsClockHistoryAndCooldownState() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("workflow", 100_000L)
        assertFalse(guard.canExecute("workflow", 10_000L, false, 100_001L).allowed)

        guard.reset()

        assertTrue(guard.canExecute("workflow", 10_000L, false, 100_001L).allowed)
        assertTrue(guard.canExecute("workflow", 0L, false, 1L).allowed)
    }
}
