package com.maino.evolve.learning

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.LearningProposalEntity
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.learning.data.LearningAnalysisCoordinator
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
    @Test fun approvingProposalAtomicallyCreatesAnEditableDraftWithoutExecution() = runBlocking {
        val proposal = LearningProposalEntity(
            id = "proposal-approved",
            patternId = "pattern-approved",
            title = "Morning mail routine",
            explanation = "Repeated app routine.",
            proposalJson = validProposalJson("proposal-approved"),
            confidence = 0.85f,
            riskLevel = "LOW",
            support = 4,
            createdAt = 1_760_000_000_000L
        )
        database.learningProposalDao().insertIfNew(proposal)

        assertTrue(LearningAnalysisCoordinator(database).decideProposal(proposal.id, approved = true))

        assertEquals("APPROVED", database.learningProposalDao().getById(proposal.id)?.status)
        val record = database.workflowDao().observeAll().first().single()
        assertEquals("DRAFT", record.status)
        val flow = AutomationFlowCodec.decode(record.steps)
        assertEquals(AutomationBlockType.TIME_OF_DAY, flow.nodes.first().type)
        assertEquals(AutomationBlockType.OPEN_APP, flow.nodes[1].type)
        assertEquals(AutomationBlockType.LOG_EVENT, flow.nodes[2].type)
        assertEquals(AutomationBlockType.END, flow.nodes.last().type)
        assertTrue(flow.constraints.contains("NO_AUTOMATIC_EXECUTION"))
        assertTrue(flow.constraints.contains("DRAFT_ONLY_NOT_ENABLED"))
    }

    @Test fun draftCreationFailureRollsBackProposalApproval() = runBlocking {
        val proposal = LearningProposalEntity(
            id = "proposal-invalid",
            patternId = "pattern-invalid",
            title = "Invalid draft",
            explanation = "Malformed payload.",
            proposalJson = """{"schemaVersion":99}""",
            confidence = 0.8f,
            riskLevel = "LOW",
            support = 4,
            createdAt = 1_760_000_000_000L
        )
        database.learningProposalDao().insertIfNew(proposal)

        assertTrue(runCatching {
            LearningAnalysisCoordinator(database).decideProposal(proposal.id, approved = true)
        }.isFailure)
        assertEquals("PENDING", database.learningProposalDao().getById(proposal.id)?.status)
        assertTrue(database.workflowDao().observeAll().first().isEmpty())
    }

    @Test fun rejectingProposalNeverCreatesAWorkflowDraft() = runBlocking {
        val proposal = LearningProposalEntity(
            id = "proposal-rejected",
            patternId = "pattern-rejected",
            title = "Rejected routine",
            explanation = "User declined.",
            proposalJson = validProposalJson("proposal-rejected"),
            confidence = 0.7f,
            riskLevel = "LOW",
            support = 3,
            createdAt = 1_760_000_000_000L
        )
        database.learningProposalDao().insertIfNew(proposal)

        assertTrue(LearningAnalysisCoordinator(database).decideProposal(proposal.id, approved = false))
        assertEquals("REJECTED", database.learningProposalDao().getById(proposal.id)?.status)
        assertTrue(database.workflowDao().observeAll().first().isEmpty())
    }

    private fun validProposalJson(id: String) = """
        {
          "schemaVersion": 1,
          "id": "$id",
          "patternId": "pattern-$id",
          "title": "Morning mail routine",
          "explanation": "Observed repeatedly.",
          "trigger": {
            "kind": "TIME_OF_DAY",
            "description": "Around 08:00",
            "parameters": {"startHour": "8", "endHour": "9", "daysOfWeek": "1,2,3,4,5"}
          },
          "conditions": [],
          "actions": [
            {
              "type": "StartActivity",
              "description": "Open mail",
              "parameters": {"package": "com.example.mail"},
              "risk": "LOW"
            },
            {
              "type": "ObservedUiInteraction",
              "description": "Observed compose control",
              "parameters": {"view": "compose"},
              "risk": "HIGH"
            }
          ],
          "requiredPermissions": [],
          "confidence": 0.85,
          "riskLevel": "HIGH",
          "editable": true,
          "createdAt": 1760000000000
        }
    """.trimIndent()

}
