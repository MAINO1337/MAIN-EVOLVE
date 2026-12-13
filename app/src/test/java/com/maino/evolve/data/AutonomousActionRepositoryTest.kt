package com.maino.evolve.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutonomousActionRepositoryTest {
    private class FakeDao : AutonomousActionDao {
        private val records = linkedMapOf<String, AutonomousActionRecord>()
        override suspend fun upsert(record: AutonomousActionRecord) { records[record.id] = record }
        override suspend fun getById(id: String): AutonomousActionRecord? = records[id]
        override fun observeRecent(): Flow<List<AutonomousActionRecord>> = flowOf(records.values.toList())
        override suspend fun deleteById(id: String) { records.remove(id) }
        override suspend fun pruneCompleted(before: Long) {
            records.entries.removeAll { (_, record) ->
                record.status in setOf("COMPLETE", "CANCELLED") && record.createdAt < before
            }
        }
    }

    @Test fun recordsExecutionAndVerifiedOutcome() = runBlocking {
        val dao = FakeDao()
        val repository = AutonomousActionRepository(dao)
        val id = repository.begin("PHONE_OPTIMIZER", "Adaptive timeout", "Applying policy.")
        assertEquals("RUNNING", dao.getById(id)?.status)
        repository.finish(id, "COMPLETE", "Android confirmed the new value.")
        val completed = dao.getById(id)
        assertNotNull(completed)
        assertEquals("COMPLETE", completed?.status)
        assertEquals("Android confirmed the new value.", completed?.detail)
        assertNotNull(completed?.completedAt)
    }

    @Test fun deletesActionHistoryEntry() = runBlocking {
        val dao = FakeDao()
        val repository = AutonomousActionRepository(dao)
        val id = repository.begin("STORAGE_AUDIT", "Storage scan", "Started.")
        repository.delete(id)
        assertNull(dao.getById(id))
    }

    @Test fun rejectsUnknownTerminalStatus() = runBlocking {
        val repository = AutonomousActionRepository(FakeDao())
        val id = repository.begin("TEST", "Test", "Started.")
        val failure = runCatching { repository.finish(id, "MAYBE", "Unknown.") }
        assertEquals(true, failure.isFailure)
    }
}
