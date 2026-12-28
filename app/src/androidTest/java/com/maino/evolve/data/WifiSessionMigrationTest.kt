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

/** Real v6 -> v7 migration fixture; pre-existing application rows must remain readable. */
@RunWith(AndroidJUnit4::class)
class WifiSessionMigrationTest {
    @Test fun versionSixDatabaseMigratesToSevenAndKeepsExistingEvents() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "wifi-session-v6-${System.nanoTime()}.db"
        val legacy = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE device_events (id TEXT NOT NULL, type TEXT NOT NULL, source TEXT NOT NULL, timestamp INTEGER NOT NULL, summary TEXT NOT NULL, attributes TEXT NOT NULL, PRIMARY KEY(id))")
                        db.execSQL("CREATE TABLE workflow_records (id TEXT NOT NULL, name TEXT NOT NULL, steps TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, generation INTEGER NOT NULL, parentIds TEXT NOT NULL, origin TEXT NOT NULL DEFAULT 'MANUAL', updatedAt INTEGER NOT NULL DEFAULT 0, reviewedAt INTEGER, approvedAt INTEGER, userPurpose TEXT NOT NULL DEFAULT '', PRIMARY KEY(id))")
                        db.execSQL("CREATE TABLE genome_records (id TEXT NOT NULL, genes TEXT NOT NULL, parentIds TEXT NOT NULL, generation INTEGER NOT NULL, fitness REAL NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(id))")
                        db.execSQL("CREATE TABLE workflow_run_records (id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, trigger TEXT NOT NULL, state TEXT NOT NULL, startedAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, finishedAt INTEGER, trace TEXT NOT NULL, blockedReason TEXT NOT NULL, PRIMARY KEY(id))")
                        db.execSQL("CREATE INDEX index_workflow_run_records_workflowId ON workflow_run_records(workflowId)")
                        db.execSQL("CREATE INDEX index_workflow_run_records_updatedAt ON workflow_run_records(updatedAt)")
                        db.execSQL("INSERT INTO device_events (id,type,source,timestamp,summary,attributes) VALUES ('existing','WIFI_AVAILABLE','migration-test',123,'before migration','')")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        throw AssertionError("Fixture must be created at schema version 6.")
                    }
                }).build()
        )
        legacy.writableDatabase
        legacy.close()

        val migrated = Room.databaseBuilder(context, EvolveDatabase::class.java, name)
            .addMigrations(EvolveDatabase.MIGRATION_6_7)
            .build()
        try {
            val version = migrated.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getInt(0)
            }
            assertEquals(7, version)
            val event = migrated.eventDao().observeRecent().first().single()
            assertEquals("existing", event.id)
            assertEquals("before migration", event.summary)
            val journal = WifiSessionJournal(migrated.wifiSessionDao())
            journal.onValidated(1_000L)
            assertNotNull(migrated.wifiSessionDao().findOpen())
            journal.onEnded("MIGRATION_TEST", 2_000L)
            assertEquals(2_000L, migrated.wifiSessionDao().observeRecent().first().single().endedAt)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
