package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.engine.SafeFlowExecutionResult
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDashboardInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun dashboardRendersCoreControlsAndOfflineStatus() {
        composeRule.setContent {
            MaterialTheme {
                EvolveDashboard(
                    events = emptyList<DeviceEvent>(),
                    learningEvents = emptyList(),
                    totalEventCount = 0,
                    workflows = emptyList(),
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
                    onRunLocalFlow = { _, _, complete -> complete(SafeFlowExecutionResult(false, emptyList(), emptyMap(), "Test callback.")) },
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
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CLEAR HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("> Real-world automation: disabled").performScrollTo().assertIsDisplayed()
    }
}
