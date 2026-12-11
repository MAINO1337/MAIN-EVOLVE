package com.maino.evolve

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Launch-level smoke tests. These exercise the real Activity, dependency
 * initialization, Room setup and Compose dashboard rather than rendering the
 * dashboard in isolation with mocked callbacks.
 */
@RunWith(AndroidJUnit4::class)
class MainActivitySmokeInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityLaunchesAndShowsPrimaryDashboard() {
        composeRule.onNodeWithText("MAINO EVOLVE").assertExists()
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").assertExists()
        composeRule.onNodeWithText("EXECUTION JOURNAL").assertExists()
    }

    @Test
    fun mainActivityRemainsResponsiveAfterInitialComposition() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GENERATE STARTER WORKFLOW").assertExists()
        composeRule.onNodeWithText("CLEAR HISTORY").assertExists()
    }
}
