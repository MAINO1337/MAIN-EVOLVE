package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GenomeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(genome: GenomeRecord)

    @Query("SELECT * FROM genome_records ORDER BY createdAt DESC LIMIT 30")
    fun observeRecent(): Flow<List<GenomeRecord>>

    @Query("SELECT * FROM genome_records ORDER BY createdAt DESC LIMIT 30")
    suspend fun getRecent(): List<GenomeRecord>

    @Query("DELETE FROM genome_records")
    suspend fun deleteAll(): Int
}
