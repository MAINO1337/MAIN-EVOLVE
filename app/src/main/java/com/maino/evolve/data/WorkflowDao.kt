package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workflow: WorkflowRecord)

    @Query("SELECT * FROM workflow_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WorkflowRecord>>

    @Query("DELETE FROM workflow_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM workflow_records")
    fun observeCount(): Flow<Int>
}
