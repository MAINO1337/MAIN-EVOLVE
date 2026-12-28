package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WifiSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: WifiSessionRecord)

    @Query("SELECT * FROM wifi_session_records WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun findOpen(): WifiSessionRecord?

    @Query("UPDATE wifi_session_records SET lastValidatedAt = :validatedAt WHERE id = :id AND endedAt IS NULL")
    suspend fun updateLastValidated(id: String, validatedAt: Long): Int

    @Query("UPDATE wifi_session_records SET endedAt = :endedAt, endReason = :reason WHERE endedAt IS NULL")
    suspend fun endOpen(endedAt: Long, reason: String): Int

    @Query("SELECT * FROM wifi_session_records ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<WifiSessionRecord>>
}
