package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes network validation/loss callbacks to prevent duplicate open sessions. */
class WifiSessionJournal(private val dao: WifiSessionDao) {
    private val mutex = Mutex()

    suspend fun onValidated(now: Long = System.currentTimeMillis()) = mutex.withLock {
        val timestamp = now.coerceAtLeast(1L)
        val open = dao.findOpen()
        if (open == null) {
            dao.insert(WifiSessionRecord(UUID.randomUUID().toString(), timestamp, timestamp))
        } else {
            dao.updateLastValidated(open.id, timestamp)
        }
    }

    suspend fun onEnded(reason: String, now: Long = System.currentTimeMillis()) = mutex.withLock {
        dao.endOpen(now.coerceAtLeast(1L), reason.take(80))
    }
}
