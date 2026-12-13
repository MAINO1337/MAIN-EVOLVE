package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AutonomousActionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: AutonomousActionRecord)

    @Query("SELECT * FROM autonomous_action_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AutonomousActionRecord?

    @Query("SELECT * FROM autonomous_action_records ORDER BY createdAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<AutonomousActionRecord>>

    @Query("DELETE FROM autonomous_action_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM autonomous_action_records WHERE status IN ('COMPLETE', 'CANCELLED') AND createdAt < :before")
    suspend fun pruneCompleted(before: Long)
}
