package com.maino.evolve

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityNavigationInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun automationStudioIsASeparateNavigationDestination() {
        composeRule.onNodeWithText("OPEN AUTOMATION STUDIO").performScrollTo().performClick()
        composeRule.onNodeWithText("AUTOMATION STUDIO").assertIsDisplayed()
        composeRule.onNodeWithText("CLOSE").performScrollTo().performClick()
        composeRule.onNodeWithText("MAINO EVOLVE").performScrollTo().assertIsDisplayed()
    }
}
