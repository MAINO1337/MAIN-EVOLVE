package com.maino.evolve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DeviceEvent::class, WorkflowRecord::class, GenomeRecord::class, WorkflowExecutionRecord::class],
    version = 4,
    exportSchema = true
)
abstract class EvolveDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun genomeDao(): GenomeDao
    abstract fun workflowExecutionDao(): WorkflowExecutionDao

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

        @Volatile private var instance: EvolveDatabase? = null
        fun getInstance(context: Context): EvolveDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                EvolveDatabase::class.java,
                "maino_evolve.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
        }
    }
}
