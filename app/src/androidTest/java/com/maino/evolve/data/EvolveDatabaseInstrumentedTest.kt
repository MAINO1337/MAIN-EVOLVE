package com.maino.evolve.data

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode

import android.content.Context
import org.junit.Assert.assertNotNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDatabaseInstrumentedTest {
    private lateinit var database: EvolveDatabase

    @Before fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun closeDatabase() {
        database.close()
    }

    @Test fun workflowDraftCanBePersistedAndReadBack() = runBlocking {
        val draft = WorkflowRecord(
            id = "test-draft",
            name = "Network test",
            steps = "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nEND",
            createdAt = 100L
        )
        database.workflowDao().upsert(draft)
        val stored = database.workflowDao().observeAll().first()
        assertEquals(1, stored.size)
        assertEquals(draft, stored.single())
    }

    @Test fun deviceEventsCanBePersistedAndCounted() = runBlocking {
        database.eventDao().insert(
            DeviceEvent("event-1", "SCREEN_ON", "instrumented-test", 100L, "Display on")
        )
        assertEquals(1, database.eventDao().observeCount().first())
        assertTrue(database.eventDao().observeRecent().first().isNotEmpty())
    }

    @Test fun allObservationHistoryCanBeDeleted() = runBlocking {
        database.eventDao().insert(DeviceEvent("delete-me", "SCREEN_OFF", "test", 10L, "off"))
        assertEquals(1, database.eventDao().deleteAll())
        assertEquals(0, database.eventDao().observeCount().first())
    }

    @Test fun oldEventsCanBePruned() = runBlocking {
        database.eventDao().insert(DeviceEvent("old", "OLD", "test", 1L, "old"))
        database.eventDao().insert(DeviceEvent("new", "NEW", "test", Long.MAX_VALUE, "new"))
        assertEquals(1, database.eventDao().deleteOlderThan(2L))
        assertEquals("new", database.eventDao().observeRecent().first().single().id)
    }

    @Test fun workflowExecutionHistoryPersistsAndRecoversRunningRecords() = runBlocking {
        val dao = database.workflowExecutionDao()
        val running = WorkflowExecutionRecord(
            id = "execution-1",
            workflowId = "workflow-1",
            workflowName = "Recovery test",
            trigger = "MANUAL",
            startedAt = 100L,
            finishedAt = 100L,
            completed = false,
            trace = "RUNNING",
            blockedReason = "RUNNING"
        )
        dao.insert(running)
        assertEquals(running, dao.findById("execution-1"))
        assertEquals(listOf(running), dao.findRunning())

        val completed = running.copy(
            finishedAt = 150L,
            completed = true,
            trace = "TRIGGER MATCH\nFLOW END",
            blockedReason = ""
        )
        dao.insert(completed)
        assertTrue(dao.findRunning().isEmpty())
        assertEquals(completed, dao.observeRecent().first().single())
    }

    @Test fun genomeRecordsCanBePersisted() = runBlocking {
        val record = GenomeRecord("genome-1", "TRIGGER:NETWORK_LOST\nEND", "parent-1", 2, 0.9, 100L)
        database.genomeDao().upsert(record)
        assertEquals(record, database.genomeDao().observeRecent().first().single())
        assertEquals(record, database.genomeDao().getRecent().single())
    }

    @Test fun workflowApprovalCanBePersistedAndRevoked() = runBlocking {
        val record = WorkflowApprovalRecord(
            workflowId = "approved-workflow",
            scopeFingerprint = "fingerprint",
            approvedAt = 200L,
            approvedCapabilities = "",
            status = WorkflowApprovalRecord.STATUS_ACTIVE
        )
        val dao = database.workflowApprovalDao()
        dao.upsert(record)
        assertEquals(record, dao.find("approved-workflow"))
        assertEquals(1, dao.revoke("approved-workflow", 300L))
        val revoked = dao.find("approved-workflow")
        assertEquals(WorkflowApprovalRecord.STATUS_REVOKED, revoked?.status)
        assertEquals(300L, revoked?.revokedAt)
        assertTrue(dao.getActive().isEmpty())
    }

    @Test fun versionFourMigrationPreservesExecutionHistoryAndAddsApprovals() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "maino-evolve-v4-migration-test.db"
        context.deleteDatabase(databaseName)
        val oldDatabase = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null)
        oldDatabase.execSQL("CREATE TABLE device_events (id TEXT NOT NULL, type TEXT NOT NULL, source TEXT NOT NULL, timestamp INTEGER NOT NULL, summary TEXT NOT NULL, attributes TEXT NOT NULL, PRIMARY KEY(id))")
        oldDatabase.execSQL("CREATE TABLE workflow_records (id TEXT NOT NULL, name TEXT NOT NULL, steps TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, generation INTEGER NOT NULL, parentIds TEXT NOT NULL, PRIMARY KEY(id))")
        oldDatabase.execSQL("CREATE TABLE genome_records (id TEXT NOT NULL, genes TEXT NOT NULL, parentIds TEXT NOT NULL, generation INTEGER NOT NULL, fitness REAL NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(id))")
        oldDatabase.execSQL("CREATE TABLE workflow_executions (id TEXT NOT NULL, workflowId TEXT NOT NULL, workflowName TEXT NOT NULL, trigger TEXT NOT NULL, startedAt INTEGER NOT NULL, finishedAt INTEGER NOT NULL, completed INTEGER NOT NULL, trace TEXT NOT NULL, blockedReason TEXT NOT NULL, PRIMARY KEY(id))")
        oldDatabase.execSQL("CREATE INDEX index_workflow_executions_startedAt ON workflow_executions(startedAt)")
        oldDatabase.execSQL("CREATE INDEX index_workflow_executions_workflowId ON workflow_executions(workflowId)")
        oldDatabase.execSQL("INSERT INTO workflow_executions VALUES ('legacy-execution', 'workflow-1', 'Legacy', 'MANUAL', 10, 11, 0, 'BLOCKED', 'legacy reason')")
        oldDatabase.version = 4
        oldDatabase.close()

        val migrated = Room.databaseBuilder(context, EvolveDatabase::class.java, databaseName)
            .addMigrations(EvolveDatabase.MIGRATION_4_5)
            .build()
        try {
            val execution = migrated.workflowExecutionDao().findById("legacy-execution")
            assertNotNull("Version-4 execution history must survive migration.", execution)
            val approval = WorkflowApprovalRecord(
                workflowId = "workflow-1",
                scopeFingerprint = "migration-test",
                approvedAt = 20L,
                approvedCapabilities = ""
            )
            migrated.workflowApprovalDao().upsert(approval)
            assertEquals(approval, migrated.workflowApprovalDao().find("workflow-1"))
        } finally {
            migrated.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun savingUnchangedFlowPreservesApprovalButEditingInvalidatesIt() = runBlocking {
        val repository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
        val flow = AutomationFlow(
            id = "workflow-approval-preservation",
            name = "Preserve approval",
            nodes = listOf(
                AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ),
            connections = listOf(AutomationConnection("trigger", "NEXT", "end"))
        )
        repository.saveFlow(flow)
        database.workflowDao().updateStatus(flow.id, "APPROVED")
        repository.saveFlow(flow)
        assertEquals("APPROVED", database.workflowDao().findById(flow.id)?.status)

        repository.saveFlow(flow.copy(name = "Changed workflow"))
        assertEquals("DRAFT", database.workflowDao().findById(flow.id)?.status)
    }

    @Test fun approvalCompareAndSetRejectsAWorkflowEditedAfterAssessment() = runBlocking {
        val dao = database.workflowDao()
        val original = WorkflowRecord(
            id = "approval-race",
            name = "Original",
            steps = "validated-snapshot",
            createdAt = 1L
        )
        dao.upsert(original)

        // Simulate a concurrent save after approval assessment but before status commit.
        dao.upsert(original.copy(name = "Edited", steps = "different-snapshot"))
        assertEquals(0, dao.approveIfUnchanged(
            original.id,
            expectedName = original.name,
            expectedSteps = original.steps
        ))
        assertEquals("DRAFT", dao.findById(original.id)?.status)
    }

    @Test fun approvalRepositoryPersistsApprovalRevalidatesEditsAndRevokes() = runBlocking {
        val workflowRepository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
        val approvalRepository = WorkflowApprovalRepository(
            database.workflowDao(),
            database.workflowApprovalDao()
        )
        val flow = AutomationFlow(
            id = "approval-repository-integration",
            name = "Approval repository integration",
            nodes = listOf(
                AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
                AutomationNode(
                    id = "log",
                    type = AutomationBlockType.LOG_EVENT,
                    config = mapOf("message" to "approval integration test")
                ),
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ),
            connections = listOf(
                AutomationConnection("trigger", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )

        workflowRepository.saveFlow(flow)
        assertTrue(approvalRepository.approve(flow.id, userConfirmed = false).isFailure)
        assertEquals("DRAFT", database.workflowDao().findById(flow.id)?.status)
        assertFalse(approvalRepository.isApprovedAndCurrent(flow.id))

        val approval = approvalRepository.approve(flow.id, userConfirmed = true).getOrThrow()
        assertEquals(flow.id, approval.workflowId)
        assertEquals(WorkflowApprovalRecord.STATUS_ACTIVE, approval.status)
        assertEquals("APPROVED", database.workflowDao().findById(flow.id)?.status)
        assertTrue(approvalRepository.isApprovedAndCurrent(flow.id))

        // Re-saving the identical definition must not invalidate its approval.
        workflowRepository.saveFlow(flow)
        assertTrue(approvalRepository.isApprovedAndCurrent(flow.id))

        // A changed definition resets the workflow to DRAFT and invalidates the old receipt.
        val editedFlow = flow.copy(name = "Edited after approval")
        workflowRepository.saveFlow(editedFlow)
        assertEquals("DRAFT", database.workflowDao().findById(flow.id)?.status)
        assertFalse(approvalRepository.isApprovedAndCurrent(flow.id))
        assertEquals(
            WorkflowApprovalRecord.STATUS_REVOKED,
            database.workflowApprovalDao().find(flow.id)?.status
        )

        // The edited definition requires a fresh approval before it can be current again.
        approvalRepository.approve(flow.id, userConfirmed = true).getOrThrow()
        assertTrue(approvalRepository.isApprovedAndCurrent(flow.id))

        // Revocation is persisted and the workflow status is also withdrawn.
        assertTrue(approvalRepository.revoke(flow.id))
        assertEquals(WorkflowApprovalRecord.STATUS_REVOKED,
            database.workflowApprovalDao().find(flow.id)?.status)
        assertEquals("REVOKED", database.workflowDao().findById(flow.id)?.status)
        assertFalse(approvalRepository.isApprovedAndCurrent(flow.id))
    }


    @Test fun deletingWorkflowRevokesItsPersistedApproval() = runBlocking {
        val workflowRepository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
        val approvalRepository = WorkflowApprovalRepository(database.workflowDao(), database.workflowApprovalDao())
        val flow = AutomationFlow(
            id = "delete-approved-workflow",
            name = "Delete approved workflow",
            nodes = listOf(
                AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ),
            connections = listOf(AutomationConnection("trigger", "NEXT", "end"))
        )
        workflowRepository.saveFlow(flow)
        approvalRepository.approve(flow.id, userConfirmed = true).getOrThrow()
        assertEquals(WorkflowApprovalRecord.STATUS_ACTIVE,
            database.workflowApprovalDao().find(flow.id)?.status)

        workflowRepository.delete(flow.id)
        assertEquals(null, database.workflowDao().findById(flow.id))
        assertEquals(WorkflowApprovalRecord.STATUS_REVOKED,
            database.workflowApprovalDao().find(flow.id)?.status)
    }

}
