package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

class EventRepository(
    private val dao: EventDao,
    private val onEventRecorded: (suspend (String, String) -> Unit)? = null
) {
    fun observeRecentEvents(): Flow<List<DeviceEvent>> = dao.observeRecent()
    fun observeLearningEvents(): Flow<List<DeviceEvent>> = dao.observeLearningEvents()
    fun observeEventCount(): Flow<Int> = dao.observeCount()

    suspend fun record(type: String, source: String, summary: String, attributes: String = "") =
        recordAt(type, source, summary, attributes, System.currentTimeMillis())

    suspend fun recordAt(type: String, source: String, summary: String, attributes: String = "", timestamp: Long) {
        require(timestamp > 0L) { "Event timestamp must be positive." }
        dao.insert(DeviceEvent(UUID.randomUUID().toString(), type, source, timestamp, summary, attributes))
        onEventRecorded?.invoke(type, attributes)
        dao.pruneToLimit(MAX_EVENTS)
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
