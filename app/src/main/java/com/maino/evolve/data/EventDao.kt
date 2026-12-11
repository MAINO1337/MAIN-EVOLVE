package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: DeviceEvent)

    @Query("SELECT * FROM device_events ORDER BY timestamp DESC LIMIT 100")
    fun observeRecent(): Flow<List<DeviceEvent>>

    @Query("SELECT * FROM device_events ORDER BY timestamp DESC LIMIT 5000")
    fun observeLearningEvents(): Flow<List<DeviceEvent>>

    @Query("SELECT COUNT(*) FROM device_events")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM device_events WHERE timestamp >= :since ORDER BY timestamp ASC")
    suspend fun since(since: Long): List<DeviceEvent>

    @Query("DELETE FROM device_events")
    suspend fun deleteAll(): Int

    @Query("DELETE FROM device_events WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("DELETE FROM device_events WHERE id NOT IN (SELECT id FROM device_events ORDER BY timestamp DESC LIMIT :maxEvents)")
    suspend fun pruneToLimit(maxEvents: Int): Int
}
