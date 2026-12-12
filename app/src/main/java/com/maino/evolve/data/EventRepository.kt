package com.maino.evolve.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for observed device signals.
 *
 * Input limits are enforced before Room writes so a malformed or unexpectedly
 * verbose observer payload cannot consume the bounded local event store.
 * [clock] is injectable to make retention and timestamp behaviour deterministic.
 */
class EventRepository(
    private val dao: EventDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    fun observeRecentEvents(): Flow<List<DeviceEvent>> = dao.observeRecent()
    fun observeLearningEvents(): Flow<List<DeviceEvent>> = dao.observeLearningEvents()
    fun observeEventCount(): Flow<Int> = dao.observeCount()

    suspend fun record(type: String, source: String, summary: String, attributes: String = "") {
        val safeType = type.trim().take(MAX_TYPE_LENGTH)
        val safeSource = source.trim().take(MAX_SOURCE_LENGTH)
        val safeSummary = summary.trim().take(MAX_SUMMARY_LENGTH)
        val safeAttributes = attributes.take(MAX_ATTRIBUTES_LENGTH)
        require(safeType.isNotEmpty()) { "Event type must not be blank." }
        require(safeSource.isNotEmpty()) { "Event source must not be blank." }
        require(safeSummary.isNotEmpty()) { "Event summary must not be blank." }

        val timestamp = clock().coerceAtLeast(1L)
        val id = idFactory().trim()
        require(id.isNotEmpty()) { "Event id must not be blank." }
        dao.insert(DeviceEvent(id, safeType, safeSource, timestamp, safeSummary, safeAttributes))
        dao.pruneToLimit(MAX_EVENTS)
    }

    suspend fun clearAll() = dao.deleteAll()

    suspend fun pruneExpired(retentionDays: Int = DEFAULT_RETENTION_DAYS) {
        val safeDays = retentionDays.coerceIn(1, MAX_RETENTION_DAYS)
        val now = clock().coerceAtLeast(1L)
        val retentionMillis = safeDays.toLong() * MILLIS_PER_DAY
        val cutoff = (now - retentionMillis).coerceAtLeast(0L)
        dao.deleteOlderThan(cutoff)
        dao.pruneToLimit(MAX_EVENTS)
    }

    companion object {
        const val MAX_EVENTS = 5000
        const val DEFAULT_RETENTION_DAYS = 30
        const val MAX_RETENTION_DAYS = 365
        const val MAX_TYPE_LENGTH = 80
        const val MAX_SOURCE_LENGTH = 120
        const val MAX_SUMMARY_LENGTH = 500
        const val MAX_ATTRIBUTES_LENGTH = 2000
        private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    }
}
