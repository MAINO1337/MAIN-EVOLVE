package com.maino.evolve.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowDaoLifecycleTest {
    private lateinit var database: EvolveDatabase
    private lateinit var dao: WorkflowDao

    @Before fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            EvolveDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.workflowDao()
    }

    @After fun closeDatabase() {
        database.close()
    }

    @Test fun reviewApprovalAndArchiveUseExpectedStateAndPersistTimestamps() = runBlocking {
        dao.upsert(
            WorkflowRecord(
                id = "inferred-1",
                name = "Network recovery",
                steps = "TRIGGER:NETWORK_LOST\\nCHECK_NETWORK\\nRECORD_EVENT\\nEND",
                createdAt = 10L,
                origin = WorkflowOrigin.INFERRED,
                updatedAt = 10L
            )
        )

        assertEquals(1, dao.transitionStatus("inferred-1", WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED, 20L))
        val reviewed = requireNotNull(dao.getById("inferred-1"))
        assertEquals(WorkflowStatus.REVIEWED, reviewed.status)
        assertEquals(20L, reviewed.reviewedAt)
        assertNull(reviewed.approvedAt)

        assertEquals(1, dao.transitionStatus("inferred-1", WorkflowStatus.REVIEWED, WorkflowStatus.APPROVED, 30L))
        val approved = requireNotNull(dao.getById("inferred-1"))
        assertEquals(WorkflowStatus.APPROVED, approved.status)
        assertEquals(20L, approved.reviewedAt)
        assertEquals(30L, approved.approvedAt)

        assertEquals(1, dao.transitionStatus("inferred-1", WorkflowStatus.APPROVED, WorkflowStatus.ARCHIVED, 40L))
        assertEquals(WorkflowStatus.ARCHIVED, dao.getById("inferred-1")?.status)
    }

    @Test fun staleTransitionsAndNonInferredRecordsCannotBeChanged() = runBlocking {
        dao.upsert(
            WorkflowRecord(
                id = "manual-1",
                name = "Manual",
                steps = "manual content",
                createdAt = 10L,
                origin = WorkflowOrigin.MANUAL
            )
        )
        assertEquals(0, dao.transitionStatus("manual-1", WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED, 20L))
        assertEquals(WorkflowStatus.DRAFT, dao.getById("manual-1")?.status)
        assertEquals(0, dao.transitionStatus("missing", WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED, 20L))
    }

    @Test fun editingReviewedDraftResetsReviewAndApprovalMetadata() = runBlocking {
        dao.upsert(
            WorkflowRecord(
                id = "inferred-2",
                name = "Before",
                steps = "TRIGGER:NETWORK_LOST\\nCHECK_NETWORK\\nEND",
                createdAt = 10L,
                status = WorkflowStatus.REVIEWED,
                origin = WorkflowOrigin.INFERRED,
                updatedAt = 20L,
                reviewedAt = 20L
            )
        )
        assertEquals(1, dao.updateInferredDraft(
            "inferred-2",
            "After",
            "TRIGGER:NETWORK_AVAILABLE\\nCHECK_NETWORK\\nEND",
            "Restore network availability after a connection loss",
            30L
        ))
        val edited = requireNotNull(dao.getById("inferred-2"))
        assertEquals("After", edited.name)
        assertEquals(WorkflowStatus.DRAFT, edited.status)
        assertEquals(30L, edited.updatedAt)
        assertNull(edited.reviewedAt)
        assertNull(edited.approvedAt)
    }
}
