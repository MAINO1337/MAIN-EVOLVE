package com.maino.evolve.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.engine.AutomationOpportunity
import com.maino.evolve.engine.LearningReviewFlowFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowRepositoryLifecycleTest {
    @Test fun savingLearningReviewPersistsOriginPurposeAndReviewTimestamp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
            val opportunity = AutomationOpportunity(
                name = "Network recovery",
                trigger = "NETWORK_AVAILABLE",
                steps = listOf("TRIGGER:NETWORK_AVAILABLE", "CHECK_NETWORK", "RECORD_EVENT", "END"),
                rationale = "Repeated local network recovery sequence.",
                confidence = 0.8,
                observedOccurrences = 4,
                sourceSequence = "NETWORK_LOST -> NETWORK_AVAILABLE"
            )
            val flow = LearningReviewFlowFactory.create(
                opportunity = opportunity,
                purpose = "Resume my work when the network returns",
                preferredTiming = "When Wi-Fi becomes available"
            )

            repository.saveFlow(flow)
            val stored = database.workflowDao().findById(flow.id)

            assertNotNull(stored)
            assertEquals(WorkflowOrigin.INFERRED, stored!!.origin)
            assertEquals("Resume my work when the network returns", stored.userPurpose)
            assertEquals(WorkflowStatus.REVIEWED, stored.status)
            assertNotNull(stored.reviewedAt)
            assertNull(stored.approvedAt)
        } finally {
            database.close()
        }
    }

    @Test fun savingImportedFlowRecordsImportedOriginAndKeepsItInDraft() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
            val opportunity = AutomationOpportunity(
                name = "Network recovery",
                trigger = "NETWORK_AVAILABLE",
                steps = listOf("TRIGGER:NETWORK_AVAILABLE", "CHECK_NETWORK", "RECORD_EVENT", "END"),
                rationale = "Imported fixture.",
                confidence = 0.8,
                observedOccurrences = 4,
                sourceSequence = "IMPORTED_FIXTURE"
            )
            val flow = LearningReviewFlowFactory.create(
                opportunity = opportunity,
                purpose = "Imported fixture purpose",
                preferredTiming = "Manual"
            ).copy(sourceFormat = "AUTOMATE_FLO")

            repository.saveImportedFlow(flow)
            val stored = database.workflowDao().findById(flow.id)

            assertNotNull(stored)
            assertEquals(WorkflowOrigin.IMPORTED, stored!!.origin)
            assertEquals(WorkflowStatus.DRAFT, stored.status)
        } finally {
            database.close()
        }
    }
}
