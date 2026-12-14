package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.DeviceEvent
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
                    onCreateWorkflow = {},
                    onSaveOpportunity = { _, _ -> },
                    onSaveAutomationFlow = {},
                    onImportAutomationFlow = {},
                    onExportAutomationFlow = {},
                    onExportAutomateFlo = {},
                    onExportMacroFlow = {},
                    onClearHistory = {},
                    onDeleteWorkflow = {},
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

        // Verify dashboard content before navigating away from it.
        composeRule.onNodeWithText("MAINO EVOLVE").assertExists()
        composeRule.onNodeWithText("EVOLVE SAFE POPULATION").assertExists()
        composeRule.onNodeWithText("> Real-world automation: disabled").assertExists()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").assertExists()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").assertExists()
        composeRule.onNodeWithText("CLEAR HISTORY").assertExists()

        // Then verify the navigation action and the destination independently.
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("BLOCK PALETTE").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("AUTOMATION STUDIO").assertExists()
        composeRule.onNodeWithText("VISUAL FLOW + MACRO BUILDER").assertExists()
        composeRule.onNodeWithText("BLOCK PALETTE").assertExists()
        composeRule.onNodeWithText("SANDBOX TEST").assertExists()
    }
}
