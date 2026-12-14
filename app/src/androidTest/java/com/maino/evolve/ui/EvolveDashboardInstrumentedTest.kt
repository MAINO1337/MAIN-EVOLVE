package com.maino.evolve.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.data.DeviceEvent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EvolveDashboardInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun copilotHomeShowsCoreModulesAndQuickFlowAction() {
        composeRule.setContent {
            MaterialTheme {
                EvolveDashboard(
                    events = emptyList<DeviceEvent>(),
                    learningEvents = emptyList(),
                    totalEventCount = 0,
                    workflows = emptyList(),
                    autonomousActions = emptyList(),
                    genomes = emptyList(),
                    onEvolve = {},
                    observationEnabled = true,
                    onObservationToggle = {},
                    appUsageAccessGranted = false,
                    onEnableAppAwareness = {},
                    optimizerSnapshot = null,
                    optimizerPreferences = emptyList(),
                    onOptimizerPreferenceChanged = {},
                    onOpenOptimizerSettings = {},
                    writeSettingsAccessGranted = false,
                    onRequestWriteSettings = {},
                    onApplyScreenTimeout = {},
                    storageAudit = null,
                    storageAuditStatus = "No storage scan yet",
                    storageScanning = false,
                    onScanSharedMedia = {},
                    onCancelStorageScan = {},
                    onSelectStorageFolder = {},
                    onDeleteMediaDuplicates = {},
                    onCreateWorkflow = {},
                    onSaveOpportunity = { _, _ -> },
                    onClearHistory = {},
                    onDeleteWorkflow = {},
                    onDeleteAutonomousAction = {},
                    onSaveAutomationFlow = {},
                    onImportAutomationFlow = {},
                    onExportAutomationFlow = {},
                    onExportMacroFlow = {},
                    shizukuTerminalState = "NOT_RUNNING",
                    terminalOutput = "No terminal command executed.",
                    rishReady = false,
                    rishOutput = "Rish is not configured.",
                    onInstallRishScript = {},
                    onInstallRishDex = {},
                    onRunRishCommand = {},
                    onRunTerminalCommand = {},
                    onRunAllDiagnostics = {},
                    onRequestShizukuPermission = {}
                )
            }
        }

        composeRule.onNodeWithText("MAINO EVOLVE").fetchSemanticsNode()
        composeRule.onNodeWithText("DEVICE OPTIMIZER").fetchSemanticsNode()
        composeRule.onNodeWithText("DEEP STORAGE AUDIT").fetchSemanticsNode()
        composeRule.onNodeWithText("SCAN MEDIA").fetchSemanticsNode()
        composeRule.onNodeWithText("HANDBOOK").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("AUTONOMOUS HANDBOOK").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CLOSE").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("BUILD FLOW").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("AUTOMATION STUDIO").fetchSemanticsNode()
        composeRule.onNodeWithText("VISUAL FLOW + MACRO BUILDER").fetchSemanticsNode()
        composeRule.onNodeWithText("BLOCK PALETTE").fetchSemanticsNode()
        composeRule.onNodeWithText("SANDBOX TEST").fetchSemanticsNode()
    }
}
