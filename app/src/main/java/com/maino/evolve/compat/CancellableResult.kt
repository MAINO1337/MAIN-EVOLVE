package com.maino.evolve.compat

import kotlinx.coroutines.CancellationException

/**
 * Captures ordinary operation failures without converting coroutine cancellation
 * into a recoverable device-control error.
 */
internal suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
