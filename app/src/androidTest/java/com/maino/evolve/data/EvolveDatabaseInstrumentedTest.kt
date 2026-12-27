package com.maino.evolve.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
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
            createdAt = 100L,
            userPurpose = "Reconnect the device after a network drop."
        )
        database.workflowDao().upsert(draft)
        val stored = database.workflowDao().observeAll().first()
        assertEquals(1, stored.size)
        assertEquals(draft, stored.single())
        assertEquals("Reconnect the device after a network drop.", stored.single().userPurpose)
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

    @Test fun genomeRecordsCanBePersisted() = runBlocking {
        val record = GenomeRecord("genome-1", "TRIGGER:NETWORK_LOST\nEND", "parent-1", 2, 0.9, 100L)
        database.genomeDao().upsert(record)
        assertEquals(record, database.genomeDao().observeRecent().first().single())
        assertEquals(record, database.genomeDao().getRecent().single())
    }

    @Test fun version4DatabaseMigratesPurposeColumnAndPreservesExistingDraft() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "maino-evolve-migration-4-5-test.db"
        context.deleteDatabase(databaseName)

        val legacyHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE device_events (" +
                                "id TEXT NOT NULL, type TEXT NOT NULL, source TEXT NOT NULL, " +
                                "timestamp INTEGER NOT NULL, summary TEXT NOT NULL, attributes TEXT NOT NULL, " +
                                "PRIMARY KEY(id))"
                        )
                        db.execSQL(
                            "CREATE TABLE workflow_records (" +
                                "id TEXT NOT NULL, name TEXT NOT NULL, steps TEXT NOT NULL, " +
                                "createdAt INTEGER NOT NULL, status TEXT NOT NULL, generation INTEGER NOT NULL, " +
                                "parentIds TEXT NOT NULL, origin TEXT NOT NULL DEFAULT 'MANUAL', " +
                                "updatedAt INTEGER NOT NULL DEFAULT 0, reviewedAt INTEGER, approvedAt INTEGER, " +
                                "PRIMARY KEY(id))"
                        )
                        db.execSQL(
                            "CREATE TABLE genome_records (" +
                                "id TEXT NOT NULL, genes TEXT NOT NULL, parentIds TEXT NOT NULL, " +
                                "generation INTEGER NOT NULL, fitness REAL NOT NULL, createdAt INTEGER NOT NULL, " +
                                "PRIMARY KEY(id))"
                        )
                        db.execSQL(
                            "INSERT INTO workflow_records " +
                                "(id, name, steps, createdAt, status, generation, parentIds, origin, updatedAt) " +
                                "VALUES ('legacy-draft', 'Legacy inferred draft', " +
                                "'TRIGGER:NETWORK_LOST\\nCHECK_NETWORK\\nEND', 123, 'DRAFT', 0, '', 'INFERRED', 123)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        throw AssertionError("The test fixture must start at schema version 4.")
                    }
                })
                .build()
        )
        legacyHelper.writableDatabase
        legacyHelper.close()

        val migratedDatabase = Room.databaseBuilder(
            context,
            EvolveDatabase::class.java,
            databaseName
        ).addMigrations(EvolveDatabase.MIGRATION_4_5, EvolveDatabase.MIGRATION_5_6, EvolveDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()

        try {
            val migrated = migratedDatabase.workflowDao().getById("legacy-draft")
            assertTrue(migrated != null)
            assertEquals("Legacy inferred draft", migrated?.name)
            assertEquals("INFERRED", migrated?.origin)
            assertEquals("", migrated?.userPurpose)
        } finally {
            migratedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }
}
