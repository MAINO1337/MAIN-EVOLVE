package com.maino.evolve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LearningProposalDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(proposal: LearningProposalEntity): Long

    @Query("SELECT * FROM learning_proposals WHERE status = 'PENDING' ORDER BY confidence DESC, createdAt DESC")
    fun observePending(): Flow<List<LearningProposalEntity>>

    @Query("SELECT * FROM learning_proposals WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LearningProposalEntity?

    /** A proposal can be decided only once while it is pending. */
    @Query("UPDATE learning_proposals SET status = :newStatus WHERE id = :id AND status = 'PENDING'")
    suspend fun decidePending(id: String, newStatus: String): Int

    @Query("DELETE FROM learning_proposals WHERE status != 'PENDING' AND createdAt < :cutoff")
    suspend fun deleteResolvedBefore(cutoff: Long): Int

    @Query("DELETE FROM learning_proposals")
    suspend fun deleteAll(): Int
}
