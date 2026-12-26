package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.engine.SafeFlowExecutionResult
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDashboardInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()


    @Test fun approvedAutomationStudioExposesWorkingScheduleAction() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER, config = mapOf("event" to "SCHEDULED"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            id = "approved-schedule-flow",
            name = "Approved scheduled flow",
            nodes = listOf(trigger, end),
            connections = listOf(AutomationConnection(trigger.id, toNodeId = end.id))
        )
        val workflow = WorkflowRecord(
            id = flow.id,
            name = flow.name,
            steps = AutomationFlowCodec.encode(flow),
            createdAt = 1L,
            status = "APPROVED",
            origin = "INFERRED",
            approvedAt = 1L,
            userPurpose = "Record a scheduled local event."
        )
        var scheduledId: String? = null
        var interval = -1L
        var maximumRuns = -1
        composeRule.setContent {
            MaterialTheme {
                AutomationStudio(
                    workflows = listOf(workflow),
                    onSave = {},
                    onImport = {},
                    onExport = {},
                    onExportMacro = {},
                    onExportFlo = {},
                    onRunLocalFlow = { _, _, complete ->
                        complete(SafeFlowExecutionResult(true, listOf("FLOW END"), emptyMap()))
                    },
                    onSchedule = { id, firstRun, repeatInterval, runs ->
                        scheduledId = id
                        interval = repeatInterval
                        maximumRuns = runs
                        assertTrue(firstRun > 0L)
                    },
                    onClose = {}
                )
            }
        }
        composeRule.onNodeWithText("SCHEDULE APPROVED WORKFLOW").performScrollTo().performClick()
        assertTrue(scheduledId == flow.id)
        assertTrue(interval == 0L)
        assertTrue(maximumRuns == 1)
    }

    @Test fun dashboardRendersCoreControlsAndOfflineStatus() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "instrumented local run"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            id = "instrumented-local-runtime",
            name = "Instrumented local runtime",
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection(trigger.id, toNodeId = log.id),
                AutomationConnection(log.id, toNodeId = end.id)
            )
        )
        val workflow = WorkflowRecord(flow.id, flow.name, AutomationFlowCodec.encode(flow), 1L)
        var localRunRequested = false
        composeRule.setContent {
            MaterialTheme {
                EvolveDashboard(
                    events = emptyList<DeviceEvent>(),
                    learningEvents = emptyList(),
                    totalEventCount = 0,
                    workflows = listOf(workflow),
                    genomes = emptyList(),
                    onEvolve = {},
                    observationEnabled = true,
                    onObservationToggle = {},
                    appActivityObservationEnabled = false,
                    usageAccessGranted = false,
                    onAppActivityObservationToggle = {},
                    onRequestUsageAccess = {},
                    onCreateWorkflow = {},
                    onSaveOpportunity = { _, _, _ -> },
                    onUpdateInferredDraft = { _, _, _, _ -> },
                    onTransitionWorkflowStatus = { _, _ -> },
                    onClearHistory = {},
                    onDeleteWorkflow = {},
                    onSaveAutomationFlow = {},
                    onRunLocalFlow = { _, _, complete ->
                        localRunRequested = true
                        complete(SafeFlowExecutionResult(true, listOf("FLOW END"), emptyMap(), stepsExecuted = 3))
                    },
                    onScheduleWorkflow = { _, _, _, _ -> },
                    onCancelSchedule = {},
                    onImportAutomationFlow = {},
                    onExportAutomationFlow = {},
                    onExportMacroFlow = {},
                    onExportOriginalFlo = {},
                    shizukuTerminalState = "NOT_RUNNING",
                    terminalOutput = "No terminal command executed.",
                    rishReady = false,
                    rishOutput = "Rish is not configured.",
                    onInstallRishScript = {},
                    onInstallRishDex = {},
                    onRunRishCommand = {},
                    onRunTerminalCommand = {},
                    onRequestShizukuPermission = {}
                )
            }
        }

        composeRule.onNodeWithText("MAINO EVOLVE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("EVOLVE ELIGIBLE SAFE POPULATION").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").performClick()
        composeRule.onNodeWithText("RUN LOCAL SAFE FLOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RUN LOCAL SAFE FLOW").performClick()
        composeRule.onNodeWithText("LOCAL EXECUTION COMPLETED").performScrollTo().assertIsDisplayed()
        assertTrue(localRunRequested)
        composeRule.onNodeWithText("CLOSE").performScrollTo().performClick()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CLEAR HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("> Real-world automation: disabled").performScrollTo().assertIsDisplayed()
    }
}
