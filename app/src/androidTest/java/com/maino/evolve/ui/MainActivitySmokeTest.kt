package com.maino.evolve.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Launch-level smoke coverage: verifies that the real application Activity can
 * start, compose its dashboard and expose the primary navigation surface.
 *
 * This deliberately does not grant runtime permissions or invoke device-control
 * actions. Those require explicit user consent and separate integration tests.
 */
@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun applicationLaunchesAndRendersPrimaryDashboard() {
        composeRule.onNodeWithText("MAINO EVOLVE")
            .assertIsDisplayed()

        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("CLEAR HISTORY")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
