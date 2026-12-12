package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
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
                    onSaveOpportunity = { _, _ -> },
                    onSaveAutomationFlow = {},
                    onImportAutomationFlow = {},
                    onExportAutomationFlow = {},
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

        composeRule.onNodeWithText("MAINO EVOLVE").assertExists()
        composeRule.onNodeWithText("EVOLVE SAFE POPULATION").assertExists()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").assertExists()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").assertExists()
        composeRule.onNodeWithText("CLEAR HISTORY").assertExists()
        composeRule.onNodeWithText("No device events recorded yet. Enable observation to collect local network and system signals.").assertExists()
    }
}
