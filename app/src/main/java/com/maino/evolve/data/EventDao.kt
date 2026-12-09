package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {
 @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(event: DeviceEvent)
 @Query("SELECT * FROM device_events ORDER BY timestamp DESC LIMIT 100") fun observeRecent(): Flow<List<DeviceEvent>>
 @Query("SELECT COUNT(*) FROM device_events") fun observeCount(): Flow<Int>
 @Query("SELECT * FROM device_events WHERE timestamp >= :since ORDER BY timestamp ASC") suspend fun since(since: Long): List<DeviceEvent>
}
