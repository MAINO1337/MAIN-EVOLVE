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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowRunJournalInstrumentedTest {
    @Test fun runLifecycleIsDurableAndTerminalTransitionIsIdempotent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "run-journal-${System.nanoTime()}.db"
        var database = Room.databaseBuilder(context, EvolveDatabase::class.java, name).build()
        try {
            val journal = WorkflowRunJournal(database.workflowRunDao())
            val id = journal.begin("flow-1", "Network recovery", "MANUAL", 1_000L)
            assertEquals(WorkflowRunRecord.RUNNING, database.workflowRunDao().findById(id)?.state)
            assertTrue(journal.finish(id, WorkflowRunRecord.COMPLETED, listOf("TRIGGER", "FLOW END"), now = 1_250L))
            assertFalse(journal.finish(id, WorkflowRunRecord.BLOCKED, listOf("late result"), now = 1_300L))
            database.close()
            database = Room.databaseBuilder(context, EvolveDatabase::class.java, name).build()
            val restored = database.workflowRunDao().findById(id)
            assertEquals(WorkflowRunRecord.COMPLETED, restored?.state)
            assertEquals("TRIGGER\nFLOW END", restored?.trace)
            assertEquals(1_250L, restored?.finishedAt)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun startupRecoveryMarksRunningRowsInterruptedWithoutReplayingThem() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val journal = WorkflowRunJournal(database.workflowRunDao())
            val id = journal.begin("flow-2", "Interrupted workflow", "MANUAL", 2_000L)
            assertEquals(1, journal.recoverInterrupted(2_500L))
            val recovered = database.workflowRunDao().findById(id)
            assertEquals(WorkflowRunRecord.INTERRUPTED, recovered?.state)
            assertEquals(2_500L, recovered?.finishedAt)
            assertTrue(recovered?.blockedReason.orEmpty().contains("process ended"))
            assertFalse(journal.finish(id, WorkflowRunRecord.COMPLETED, listOf("replay"), now = 3_000L))
        } finally {
            database.close()
        }
    }

    @Test fun traceIsBoundedAndOnlyKnownTerminalStatesCanFinish() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val journal = WorkflowRunJournal(database.workflowRunDao())
            val id = journal.begin("flow-3", "Large trace", "MANUAL", 3_000L)
            assertTrue(runCatching {
                journal.finish(id, WorkflowRunRecord.RUNNING, listOf("invalid"), now = 3_100L)
            }.isFailure)
            journal.finish(id, WorkflowRunRecord.BLOCKED, listOf("x".repeat(WorkflowRunRecord.MAX_TRACE_LENGTH + 100)), "blocked", 3_200L)
            assertEquals(
                WorkflowRunRecord.MAX_TRACE_LENGTH,
                database.workflowRunDao().findById(id)?.trace?.length
            )
        } finally {
            database.close()
        }
    }




    @Test fun ActivityStartupRecoveryLeavesWorkManagerRunsForLeaseRecovery() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val journal = WorkflowRunJournal(database.workflowRunDao())
            val scheduledId = journal.begin("scheduled-flow", "Scheduled flow", "SCHEDULED", 1_000L)
            val manualId = journal.begin("manual-flow", "Manual flow", "MANUAL", 1_500L)
            assertEquals(1, journal.recoverInterrupted(now = 5_000L))
            assertEquals(WorkflowRunRecord.RUNNING, database.workflowRunDao().findById(scheduledId)?.state)
            assertEquals(WorkflowRunRecord.INTERRUPTED, database.workflowRunDao().findById(manualId)?.state)
            assertEquals(1, journal.recoverStaleScheduled(now = 20_000L, staleAfterMillis = 10_000L))
            assertEquals(WorkflowRunRecord.INTERRUPTED, database.workflowRunDao().findById(scheduledId)?.state)
        } finally {
            database.close()
        }
    }

    @Test fun scheduledRecoveryDoesNotInterruptAnActiveManualRun() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val journal = WorkflowRunJournal(database.workflowRunDao())
            val scheduledId = journal.begin("scheduled-flow", "Scheduled flow", "SCHEDULED", 1_000L)
            val manualId = journal.begin("manual-flow", "Manual flow", "MANUAL", 1_500L)
            assertEquals(1, journal.recoverStaleScheduled(now = 5_000L, staleAfterMillis = 1_000L))
            assertEquals(WorkflowRunRecord.INTERRUPTED, database.workflowRunDao().findById(scheduledId)?.state)
            assertEquals(WorkflowRunRecord.RUNNING, database.workflowRunDao().findById(manualId)?.state)
        } finally {
            database.close()
        }
    }

    @Test fun versionSixMigrationAddsScheduleTableAndIndexesWithoutDroppingRunHistory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "workflow-schedule-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(database: SupportSQLiteDatabase) {
                        database.execSQL("CREATE TABLE legacy_marker (id TEXT NOT NULL PRIMARY KEY)")
                        database.execSQL("INSERT INTO legacy_marker VALUES ('preserved')")
                        database.execSQL(
                            "CREATE TABLE workflow_run_records (" +
                                "id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, " +
                                "trigger TEXT NOT NULL, state TEXT NOT NULL, startedAt INTEGER NOT NULL, " +
                                "updatedAt INTEGER NOT NULL, finishedAt INTEGER, trace TEXT NOT NULL, " +
                                "blockedReason TEXT NOT NULL, PRIMARY KEY(id))"
                        )
                        database.execSQL("INSERT INTO workflow_run_records VALUES ('run-1','flow-1','Run','MANUAL','COMPLETED',1,2,2,'done','')")
                    }
                    override fun onUpgrade(database: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }).build()
        )
        try {
            val database = helper.writableDatabase
            EvolveDatabase.MIGRATION_6_7.migrate(database)
            database.query("SELECT id FROM legacy_marker").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("preserved", cursor.getString(0))
            }
            database.query("SELECT id, state FROM workflow_run_records").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("run-1", cursor.getString(0))
                assertEquals("COMPLETED", cursor.getString(1))
            }
            database.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='workflow_schedule_records'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            database.query("SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name IN ('index_workflow_schedule_records_workflowId','index_workflow_schedule_records_state','index_workflow_schedule_records_nextRunAtMillis')").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(3, cursor.getInt(0))
            }
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun versionFiveMigrationCreatesJournalTableAndIndexesWithoutTouchingExistingTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "run-journal-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(database: SupportSQLiteDatabase) {
                        database.execSQL("CREATE TABLE legacy_marker (id TEXT NOT NULL PRIMARY KEY)")
                        database.execSQL("INSERT INTO legacy_marker VALUES ('preserved')")
                    }
                    override fun onUpgrade(database: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }).build()
        )
        try {
            val database = helper.writableDatabase
            EvolveDatabase.MIGRATION_5_6.migrate(database)
            database.query("SELECT id FROM legacy_marker").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("preserved", cursor.getString(0))
            }
            database.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='workflow_run_records'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            database.query("SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name IN ('index_workflow_run_records_workflowId','index_workflow_run_records_updatedAt')").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2, cursor.getInt(0))
            }
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
