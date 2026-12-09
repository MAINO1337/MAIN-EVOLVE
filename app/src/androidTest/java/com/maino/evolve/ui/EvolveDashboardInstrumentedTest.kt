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
                    totalEventCount = 0,
                    workflows = emptyList(),
                    genomes = emptyList(),
                    observationEnabled = true,
                    onObservationToggle = {},
                    onCreateWorkflow = {},
                    onSaveOpportunity = { _, _ -> },
                    onClearHistory = {},
                    onDeleteWorkflow = {}
                )
            }
        }

        composeRule.onNodeWithText("MAINO EVOLVE").assertExists()
        composeRule.onNodeWithText("EVOLVE SAFE POPULATION").assertExists()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").assertExists()
        composeRule.onNodeWithText("CLEAR HISTORY").assertExists()
        composeRule.onNodeWithText("No device events recorded yet. Keep the app open to observe network and system signals.").assertExists()
    }
}
