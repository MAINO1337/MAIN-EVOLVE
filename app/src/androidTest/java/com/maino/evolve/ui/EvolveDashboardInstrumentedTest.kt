package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
                    totalEventCount = 0,
                    workflows = emptyList(),
                    approvals = emptyList(),
                    executions = emptyList(),
                    genomes = emptyList(),
                    onEvolve = {},
                    observationEnabled = true,
                    onObservationToggle = {},
                    onCreateWorkflow = {},
                    onSaveOpportunity = { _, _ -> },
                    onClearHistory = {},
                    onDeleteWorkflow = {},
                    onApproveWorkflow = {},
                    onRevokeWorkflow = {},
                    onSaveAutomationFlow = {},
                    onImportAutomationFlow = {},
                    onExportAutomationFlow = {},
                    onExportAutomateFlo = {},
                    onExportMacroFlow = {},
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

        composeRule.onNodeWithText("MAINO EVOLVE").fetchSemanticsNode()
        composeRule.onNodeWithText("EVOLVE SAFE POPULATION").fetchSemanticsNode()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").fetchSemanticsNode()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").fetchSemanticsNode()
        composeRule.onNodeWithText("CLEAR HISTORY").fetchSemanticsNode()
        composeRule.onNodeWithText("No device events recorded yet. Keep the app open to observe network and system signals.").fetchSemanticsNode()
    }
}
