package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.WorkflowRecord
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDashboardInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun dashboardRendersCoreControlsAndRequestsStudioNavigation() {
        val workflow = WorkflowRecord("instrumented-workflow", "Instrumented workflow", "TRIGGER:MANUAL\\nRECORD_EVENT\\nEND", 1L)
        var automationStudioRequested = false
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
                    onOpenAutomationStudio = { automationStudioRequested = true },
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
        assertTrue(automationStudioRequested)
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CLEAR HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("> Real-world automation: disabled").performScrollTo().assertIsDisplayed()
    }
}
