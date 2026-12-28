package com.maino.evolve.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the complete supported Room migration path, not just individual
 * migration fragments. A version-1 database is opened by the current version-6
 * Room schema and existing user data must remain readable.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseFullMigrationChainTest {
    @Test
    fun versionOneDatabaseMigratesToLatestSchemaWithoutLosingExistingEvents() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "full-migration-v1-${System.nanoTime()}.db"
        val legacy = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE device_events (" +
                                "id TEXT NOT NULL, type TEXT NOT NULL, source TEXT NOT NULL, " +
                                "timestamp INTEGER NOT NULL, summary TEXT NOT NULL, attributes TEXT NOT NULL, " +
                                "PRIMARY KEY(id))"
                        )
                        db.execSQL(
                            "INSERT INTO device_events " +
                                "(id, type, source, timestamp, summary, attributes) " +
                                "VALUES ('legacy-event', 'SCREEN_ON', 'v1-fixture', 1234, 'Legacy event', 'k=v')"
                        )
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) {
                        throw AssertionError("The fixture must be created at schema version 1.")
                    }
                })
                .build()
        )

        legacy.writableDatabase
        legacy.close()

        val migrated = Room.databaseBuilder(context, EvolveDatabase::class.java, name)
            .addMigrations(
                EvolveDatabase.MIGRATION_1_2,
                EvolveDatabase.MIGRATION_2_3,
                EvolveDatabase.MIGRATION_3_4,
                EvolveDatabase.MIGRATION_4_5,
                EvolveDatabase.MIGRATION_5_6,
                EvolveDatabase.MIGRATION_6_7
            )
            .build()

        try {
            val version = migrated.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getInt(0)
            }
            assertEquals(7, version)

            val events = migrated.eventDao().observeRecent().first()
            val restored = events.single { it.id == "legacy-event" }
            assertEquals("SCREEN_ON", restored.type)
            assertEquals("v1-fixture", restored.source)
            assertEquals(1234L, restored.timestamp)
            assertEquals("Legacy event", restored.summary)
            assertEquals("k=v", restored.attributes)

            // Verify all tables introduced by the migration chain are writable
            // through the current Room DAOs, not merely present in sqlite_master.
            val workflow = WorkflowRecord(
                id = "post-migration-workflow",
                name = "Post migration workflow",
                steps = "TRIGGER:MANUAL\nEND",
                createdAt = 2000L,
                userPurpose = "Verify current workflow schema after upgrade."
            )
            migrated.workflowDao().upsert(workflow)
            assertEquals(workflow, migrated.workflowDao().getById(workflow.id))

            val genome = GenomeRecord(
                id = "post-migration-genome",
                genes = "TRIGGER:MANUAL\nEND",
                parentIds = "",
                generation = 1,
                fitness = 0.75,
                createdAt = 2001L
            )
            migrated.genomeDao().upsert(genome)
            assertEquals(genome, migrated.genomeDao().getRecent().single())

            val journal = WorkflowRunJournal(migrated.workflowRunDao())
            val runId = journal.begin(workflow.id, workflow.name, "MANUAL", 3000L)
            assertNotNull(migrated.workflowRunDao().findById(runId))
            assertEquals(
                WorkflowRunRecord.RUNNING,
                migrated.workflowRunDao().findById(runId)?.state
            )
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
