package com.maino.evolve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DeviceEvent::class, WorkflowRecord::class, GenomeRecord::class,
        WorkflowExecutionRecord::class, WorkflowApprovalRecord::class
    ],
    version = 6,
    exportSchema = true
)
abstract class EvolveDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun genomeDao(): GenomeDao
    abstract fun workflowExecutionDao(): WorkflowExecutionDao
    abstract fun workflowApprovalDao(): WorkflowApprovalDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workflow_records (" +
                        "id TEXT NOT NULL, name TEXT NOT NULL, steps TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, status TEXT NOT NULL, generation INTEGER NOT NULL, " +
                        "parentIds TEXT NOT NULL, PRIMARY KEY(id))"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS genome_records (" +
                        "id TEXT NOT NULL, genes TEXT NOT NULL, parentIds TEXT NOT NULL, " +
                        "generation INTEGER NOT NULL, fitness REAL NOT NULL, createdAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(id))"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workflow_executions (" +
                        "id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, " +
                        "trigger TEXT NOT NULL, startedAt INTEGER NOT NULL, finishedAt INTEGER NOT NULL, " +
                        "completed INTEGER NOT NULL, trace TEXT NOT NULL, blockedReason TEXT NOT NULL, PRIMARY KEY(id))"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_executions_startedAt ON workflow_executions(startedAt)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_executions_workflowId ON workflow_executions(workflowId)")
            }
        }

        // Version 4 already contains this branch's execution-history schema.
        // Add approvals independently; do not replace or recreate workflow_executions.
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workflow_approvals (" +
                        "workflowId TEXT NOT NULL, scopeFingerprint TEXT NOT NULL, " +
                        "approvedAt INTEGER NOT NULL, approvedCapabilities TEXT NOT NULL, " +
                        "status TEXT NOT NULL, revokedAt INTEGER, PRIMARY KEY(workflowId))"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_workflow_approvals_status_approvedAt " +
                        "ON workflow_approvals(status, approvedAt)"
                )
            }
        }

        // Version 5 already contains workflow execution history and approval receipts.
        // Add lifecycle metadata without recreating or replacing either table.
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN origin TEXT NOT NULL DEFAULT 'MANUAL'")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN reviewedAt INTEGER")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN approvedAt INTEGER")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN userPurpose TEXT NOT NULL DEFAULT ''")
                database.execSQL("UPDATE workflow_records SET updatedAt = createdAt WHERE updatedAt = 0")
                database.execSQL(
                    "UPDATE workflow_records SET approvedAt = (" +
                        "SELECT approvedAt FROM workflow_approvals " +
                        "WHERE workflowId = workflow_records.id AND status = 'ACTIVE' LIMIT 1" +
                    ") WHERE status = 'APPROVED' AND EXISTS (" +
                        "SELECT 1 FROM workflow_approvals " +
                        "WHERE workflowId = workflow_records.id AND status = 'ACTIVE')"
                )
                database.execSQL(
                    "UPDATE workflow_records SET reviewedAt = approvedAt " +
                        "WHERE status = 'APPROVED' AND approvedAt IS NOT NULL"
                )
            }
        }

        @Volatile private var instance: EvolveDatabase? = null
        fun getInstance(context: Context): EvolveDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                EvolveDatabase::class.java,
                "maino_evolve.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build().also { instance = it }
        }
    }
}
