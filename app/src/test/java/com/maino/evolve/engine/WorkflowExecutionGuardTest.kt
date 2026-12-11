package com.maino.evolve.engine

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowExecutionGuardTest {
    @Test fun enforcesCooldownForAutomaticRuns() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("wifi-recovery", 10_000L)
        assertFalse(guard.canExecute("wifi-recovery", 5_000L, false, 14_999L).allowed)
        assertTrue(guard.canExecute("wifi-recovery", 5_000L, false, 15_000L).allowed)
    }

    @Test fun manualInvocationBypassesAutomaticCooldown() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("routine", 10_000L)
        assertTrue(guard.canExecute("routine", 60_000L, true, 10_001L).allowed)
    }

    @Test fun blocksRapidRepeatedAutomaticExecutions() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("routine", 10_000L)
        guard.recordExecution("routine", 11_000L)
        guard.recordExecution("routine", 12_000L)
        assertFalse(guard.canExecute("routine", 0L, false, 13_000L).allowed)
    }

    @Test fun blocksLongTriggerChainsAcrossDifferentWorkflows() {
        val guard = WorkflowExecutionGuard(maximumChainSize = 3)
        guard.recordExecution("a", 10_000L)
        guard.recordExecution("b", 10_100L)
        guard.recordExecution("c", 10_200L)
        assertFalse(guard.canExecute("d", 0L, false, 10_300L).allowed)
    }

    @Test fun staleClockDoesNotAllowAutomaticExecution() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("routine", 20_000L)
        assertFalse(guard.canExecute("routine", 0L, false, 19_000L).allowed)
        assertTrue(runCatching { guard.recordExecution("another", 19_000L) }.isFailure)
    }

    @Test fun atomicAdmissionRecordsSuccessfulAutomaticInvocation() {
        val guard = WorkflowExecutionGuard()
        assertTrue(guard.authorizeAndRecord("wifi", 5_000L, false, 10_000L).allowed)
        val second = guard.authorizeAndRecord("wifi", 5_000L, false, 12_000L)
        assertFalse(second.allowed)
        assertTrue(second.reason.contains("Cooldown"))
    }

    @Test fun rejectedAtomicAdmissionDoesNotRecordExecution() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("wifi", 10_000L)
        assertFalse(guard.authorizeAndRecord("wifi", 5_000L, false, 12_000L).allowed)
        assertTrue(guard.authorizeAndRecord("other", 0L, false, 12_000L).allowed)
    }

    @Test fun atomicAdmissionRejectsClockRollbackWithoutMutatingHistory() {
        val guard = WorkflowExecutionGuard()
        guard.recordExecution("wifi", 20_000L)
        assertFalse(guard.authorizeAndRecord("wifi", 0L, false, 19_000L).allowed)
        assertTrue(guard.authorizeAndRecord("other", 0L, false, 20_001L).allowed)
    }

    @Test fun concurrentAtomicAdmissionsCannotBothPassSameCooldownWindow() {
        val guard = WorkflowExecutionGuard()
        val executor = Executors.newFixedThreadPool(2)
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        try {
            val attempts = (1..2).map {
                executor.submit<Boolean> {
                    ready.countDown()
                    start.await()
                    guard.authorizeAndRecord("shared-workflow", 10_000L, false, 50_000L).allowed
                }
            }
            ready.await()
            start.countDown()
            val allowedCount = attempts.count { it.get() }
            assertEquals(1, allowedCount)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun invalidInputsAreRejected() {
        val guard = WorkflowExecutionGuard()
        assertFalse(guard.canExecute("", 0L, false, 1L).allowed)
        assertFalse(guard.canExecute("routine", -1L, false, 1L).allowed)
        assertTrue(runCatching { guard.recordExecution(" ", 1L) }.isFailure)
    }
}
