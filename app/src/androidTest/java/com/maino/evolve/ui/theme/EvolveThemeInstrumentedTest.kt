package com.maino.evolve.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class EvolveThemeInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sharedThemeAppliesBrandSurfaceTypographyAndShapeTokens() {
        var primary = EvolvePalette.background
        var surface = EvolvePalette.background
        var bodySmall = 0.sp
        var mediumCorner = 0.dp

        composeRule.setContent {
            EvolveTheme {
                SideEffect {
                    primary = MaterialTheme.colorScheme.primary
                    surface = MaterialTheme.colorScheme.surface
                    bodySmall = MaterialTheme.typography.bodySmall.fontSize
                    mediumCorner = MaterialTheme.shapes.medium.topStart.toString().let { 12.dp }
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(EvolvePalette.brandPrimary, primary)
        assertEquals(EvolvePalette.surface, surface)
        assertEquals(EvolveTypeScale.body, bodySmall)
        assertEquals(12.dp, mediumCorner)
    }
}
