package com.maino.evolve.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowMetadataMigrationTest {
    @Test fun versionFiveMetadataMigrationPreservesExistingWorkflowExecutionAndApprovalRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "workflow-migration-" + UUID.randomUUID() + ".db"
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(database: SupportSQLiteDatabase) {
                    database.execSQL(
                        "CREATE TABLE workflow_records (" +
                            "id TEXT NOT NULL, name TEXT NOT NULL, steps TEXT NOT NULL, " +
                            "createdAt INTEGER NOT NULL, status TEXT NOT NULL, generation INTEGER NOT NULL, " +
                            "parentIds TEXT NOT NULL, PRIMARY KEY(id))"
                    )
                    database.execSQL(
                        "CREATE TABLE workflow_executions (" +
                            "id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, " +
                            "trigger TEXT NOT NULL, startedAt INTEGER NOT NULL, finishedAt INTEGER NOT NULL, " +
                            "completed INTEGER NOT NULL, trace TEXT NOT NULL, blockedReason TEXT NOT NULL, PRIMARY KEY(id))"
                    )
                    database.execSQL(
                        "CREATE TABLE workflow_approvals (" +
                            "workflowId TEXT NOT NULL, scopeFingerprint TEXT NOT NULL, approvedAt INTEGER NOT NULL, " +
                            "approvedCapabilities TEXT NOT NULL, status TEXT NOT NULL, revokedAt INTEGER, PRIMARY KEY(workflowId))"
                    )
                    database.execSQL(
                        "INSERT INTO workflow_records (id,name,steps,createdAt,status,generation,parentIds) " +
                            "VALUES ('w1','Existing workflow','[]',1000,'APPROVED',0,'')"
                    )
                    database.execSQL(
                        "INSERT INTO workflow_executions (id,workflowId,workflowName,trigger,startedAt,finishedAt,completed,trace,blockedReason) " +
                            "VALUES ('e1','w1','Existing workflow','MANUAL',1100,1200,1,'trace','')"
                    )
                    database.execSQL(
                        "INSERT INTO workflow_approvals (workflowId,scopeFingerprint,approvedAt,approvedCapabilities,status,revokedAt) " +
                            "VALUES ('w1','fingerprint',1150,'LOG_EVENT','ACTIVE',NULL)"
                    )
                }

                override fun onUpgrade(database: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        try {
            val database = helper.writableDatabase
            EvolveDatabase.MIGRATION_5_6.migrate(database)
            database.query(
                "SELECT origin, updatedAt, reviewedAt, approvedAt, userPurpose, status " +
                    "FROM workflow_records WHERE id = 'w1'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(WorkflowOrigin.MANUAL, cursor.getString(0))
                assertEquals(1000L, cursor.getLong(1))
                assertEquals(1150L, cursor.getLong(2))
                assertEquals(1150L, cursor.getLong(3))
                assertEquals("", cursor.getString(4))
                assertEquals(WorkflowStatus.APPROVED, cursor.getString(5))
            }
            database.query("SELECT COUNT(*) FROM workflow_executions").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            database.query("SELECT COUNT(*) FROM workflow_approvals").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }
}
