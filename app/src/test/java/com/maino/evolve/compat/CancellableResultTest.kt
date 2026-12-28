package com.maino.evolve.compat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CancellableResultTest {
    @Test
    fun cancellationIsRethrownInsteadOfCapturedAsFailure() = runBlocking {
        val cancellation = CancellationException("caller cancelled")
        val thrown = try {
            runCatchingCancellable<Int> { throw cancellation }
            null
        } catch (error: CancellationException) {
            error
        }

        assertSame(cancellation, thrown)
    }

    @Test
    fun ordinaryOperationFailureIsCaptured() = runBlocking {
        val result = runCatchingCancellable<Int> {
            throw IllegalStateException("device operation failed")
        }

        assertTrue(result.isFailure)
    }
}
