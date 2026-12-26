package com.maino.evolve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DeviceEvent::class, WorkflowRecord::class, GenomeRecord::class, WorkflowRunRecord::class, WorkflowScheduleRecord::class],
    version = 7,
    exportSchema = true
)
abstract class EvolveDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun genomeDao(): GenomeDao
    abstract fun workflowRunDao(): WorkflowRunDao
    abstract fun workflowScheduleDao(): WorkflowScheduleDao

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
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN origin TEXT NOT NULL DEFAULT 'MANUAL'")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN reviewedAt INTEGER")
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN approvedAt INTEGER")
                database.execSQL("UPDATE workflow_records SET updatedAt = createdAt WHERE updatedAt = 0")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE workflow_records ADD COLUMN userPurpose TEXT NOT NULL DEFAULT ''")
            }
        }


        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workflow_run_records (" +
                        "id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, " +
                        "trigger TEXT NOT NULL, state TEXT NOT NULL, startedAt INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, finishedAt INTEGER, trace TEXT NOT NULL, " +
                        "blockedReason TEXT NOT NULL, PRIMARY KEY(id))"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_workflow_run_records_workflowId " +
                        "ON workflow_run_records(workflowId)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_workflow_run_records_updatedAt " +
                        "ON workflow_run_records(updatedAt)"
                )
            }
        }


        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS workflow_schedule_records (" +
                        "id TEXT NOT NULL, workflowId TEXT NOT NULL, nextRunAtMillis INTEGER NOT NULL, " +
                        "intervalMillis INTEGER NOT NULL, maximumRuns INTEGER NOT NULL, completedRuns INTEGER NOT NULL, " +
                        "state TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, " +
                        "lastRunId TEXT, lastFailure TEXT NOT NULL, PRIMARY KEY(id))"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_schedule_records_workflowId ON workflow_schedule_records(workflowId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_schedule_records_state ON workflow_schedule_records(state)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_schedule_records_nextRunAtMillis ON workflow_schedule_records(nextRunAtMillis)")
            }
        }

        @Volatile private var instance: EvolveDatabase? = null
        fun getInstance(context: Context): EvolveDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                EvolveDatabase::class.java,
                "maino_evolve.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).build().also { instance = it }
        }
    }
}
