package com.maino.evolve.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDatabaseInstrumentedTest {
    private lateinit var database: EvolveDatabase

    @Before fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun closeDatabase() {
        database.close()
    }

    @Test fun workflowDraftCanBePersistedAndReadBack() = runBlocking {
        val draft = WorkflowRecord(
            id = "test-draft",
            name = "Network test",
            steps = "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND",
            createdAt = 100L
        )
        database.workflowDao().upsert(draft)
        val stored = database.workflowDao().observeAll().first()
        assertEquals(1, stored.size)
        assertEquals(draft, stored.single())
    }

    @Test fun deviceEventsCanBePersistedAndCounted() = runBlocking {
        database.eventDao().insert(
            DeviceEvent("event-1", "SCREEN_ON", "instrumented-test", 100L, "Display on")
        )
        assertEquals(1, database.eventDao().observeCount().first())
        assertTrue(database.eventDao().observeRecent().first().isNotEmpty())
    }

    @Test fun allObservationHistoryCanBeDeleted() = runBlocking {
        database.eventDao().insert(DeviceEvent("delete-me", "SCREEN_OFF", "test", 10L, "off"))
        assertEquals(1, database.eventDao().deleteAll())
        assertEquals(0, database.eventDao().observeCount().first())
    }

    @Test fun oldEventsCanBePruned() = runBlocking {
        database.eventDao().insert(DeviceEvent("old", "OLD", "test", 1L, "old"))
        database.eventDao().insert(DeviceEvent("new", "NEW", "test", Long.MAX_VALUE, "new"))
        assertEquals(1, database.eventDao().deleteOlderThan(2L))
        assertEquals("new", database.eventDao().observeRecent().first().single().id)
    }

    @Test fun autonomousActionRecordsCanBePersistedAndRemoved() = runBlocking {
        val record = AutonomousActionRecord(
            id = "action-1",
            actionType = "PHONE_OPTIMIZER",
            title = "Adaptive timeout",
            status = "COMPLETE",
            detail = "Android verified the setting.",
            createdAt = 100L,
            completedAt = 200L
        )
        database.autonomousActionDao().upsert(record)
        assertEquals(record, database.autonomousActionDao().getById("action-1"))
        assertEquals(record, database.autonomousActionDao().observeRecent().first().single())
        database.autonomousActionDao().deleteById("action-1")
        assertEquals(null, database.autonomousActionDao().getById("action-1"))
    }

    @Test fun genomeRecordsCanBePersisted() = runBlocking {
        val record = GenomeRecord("genome-1", "TRIGGER:NETWORK_LOST\nEND", "parent-1", 2, 0.9, 100L)
        database.genomeDao().upsert(record)
        assertEquals(record, database.genomeDao().observeRecent().first().single())
        assertEquals(record, database.genomeDao().getRecent().single())
    }
}
