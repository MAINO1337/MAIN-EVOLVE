package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class EventRepository(
    private val dao: EventDao,
    private val onEventRecorded: suspend (DeviceEvent) -> Unit = {}
) {
    fun observeRecentEvents(): Flow<List<DeviceEvent>> = dao.observeRecent()
    fun observeEventCount(): Flow<Int> = dao.observeCount()

    suspend fun record(type: String, source: String, summary: String, attributes: String = "") {
        val event = DeviceEvent(UUID.randomUUID().toString(), type, source, System.currentTimeMillis(), summary, attributes)
        dao.insert(event)
        dao.pruneToLimit(MAX_EVENTS)
        try {
            onEventRecorded(event)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Event persistence must survive an automation dispatch failure.
        }
    }

    suspend fun clearAll() = dao.deleteAll()

    suspend fun pruneExpired(retentionDays: Int = DEFAULT_RETENTION_DAYS) {
        val safeDays = retentionDays.coerceIn(1, 365)
        val cutoff = System.currentTimeMillis() - safeDays * MILLIS_PER_DAY
        dao.deleteOlderThan(cutoff)
        dao.pruneToLimit(MAX_EVENTS)
    }

    companion object {
        const val MAX_EVENTS = 5000
        const val DEFAULT_RETENTION_DAYS = 30
        private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    }
}
