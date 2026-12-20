package com.maino.evolve.learning

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.LearningProposalEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LearningProposalDaoTest {
    private lateinit var database: EvolveDatabase

    @Before fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            EvolveDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After fun closeDatabase() {
        database.close()
    }

    @Test fun proposalPersistsAndCanOnlyBeDecidedOnce() = runBlocking {
        val proposal = LearningProposalEntity(
            id = "proposal-1",
            patternId = "pattern-1",
            title = "Open work app",
            explanation = "Repeated weekday app transition.",
            proposalJson = """{"schemaVersion":1}""",
            confidence = 0.8f,
            riskLevel = "LOW",
            support = 4,
            createdAt = 1_700_000_000_000L
        )
        assertTrue(database.learningProposalDao().insertIfNew(proposal) > 0L)
        assertEquals(1, database.learningProposalDao().observePending().first().size)
        assertEquals(1, database.learningProposalDao().decidePending("proposal-1", "APPROVED"))
        assertEquals(0, database.learningProposalDao().decidePending("proposal-1", "REJECTED"))
        assertTrue(database.learningProposalDao().observePending().first().isEmpty())
        assertEquals("APPROVED", database.learningProposalDao().getById("proposal-1")?.status)
    }
}
