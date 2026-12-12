package com.maino.evolve.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventRepositoryTest {
    private class RecordingDao : EventDao {
        val inserted = mutableListOf<DeviceEvent>()
        var prunedTo = -1
        var deletedBefore = -1L
        override suspend fun insert(event: DeviceEvent) { inserted += event }
        override fun observeRecent(): Flow<List<DeviceEvent>> = emptyFlow()
        override fun observeLearningEvents(): Flow<List<DeviceEvent>> = emptyFlow()
        override fun observeCount(): Flow<Int> = emptyFlow()
        override suspend fun since(since: Long): List<DeviceEvent> = emptyList()
        override suspend fun deleteAll(): Int = inserted.size.also { inserted.clear() }
        override suspend fun deleteOlderThan(cutoff: Long): Int {
            deletedBefore = cutoff
            return 0
        }
        override suspend fun pruneToLimit(maxEvents: Int): Int {
            prunedTo = maxEvents
            return 0
        }
    }

    @Test fun recordTrimsAndBoundsObserverPayloadsAndUsesInjectedClock() = runBlocking {
        val dao = RecordingDao()
        val repository = EventRepository(dao, clock = { 1234L }, idFactory = { "event-1" })
        repository.record(
            type = "  ${"T".repeat(100)}  ",
            source = "  ${"S".repeat(140)}  ",
            summary = "  ${"x".repeat(600)}  ",
            attributes = "a".repeat(2500)
        )

        val saved = dao.inserted.single()
        assertEquals(80, saved.type.length)
        assertEquals(120, saved.source.length)
        assertEquals(500, saved.summary.length)
        assertEquals(2000, saved.attributes.length)
        assertEquals(1234L, saved.timestamp)
        assertEquals("event-1", saved.id)
        assertEquals(EventRepository.MAX_EVENTS, dao.prunedTo)
    }

    @Test fun recordRejectsBlankRequiredFieldsBeforeWriting() = runBlocking {
        val dao = RecordingDao()
        val repository = EventRepository(dao)
        assertTrue(runCatching { runBlocking { repository.record(" ", "source", "summary") } }.isFailure)
        assertTrue(runCatching { runBlocking { repository.record("type", " ", "summary") } }.isFailure)
        assertTrue(runCatching { runBlocking { repository.record("type", "source", " ") } }.isFailure)
        assertTrue(dao.inserted.isEmpty())
    }

    @Test fun retentionClampsDaysAndUsesInjectedTime() = runBlocking {
        val dao = RecordingDao()
        val now = 2_000_000_000_000L
        EventRepository(dao, clock = { now }).pruneExpired(Int.MAX_VALUE)
        assertEquals(now - 365L * 24L * 60L * 60L * 1000L, dao.deletedBefore)
        assertEquals(EventRepository.MAX_EVENTS, dao.prunedTo)
    }

    @Test fun retentionDoesNotProduceNegativeCutoffForEarlyClock() = runBlocking {
        val dao = RecordingDao()
        EventRepository(dao, clock = { 10L }).pruneExpired(30)
        assertEquals(0L, dao.deletedBefore)
    }
}
