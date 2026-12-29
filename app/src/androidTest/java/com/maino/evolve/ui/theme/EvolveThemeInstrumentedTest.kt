package com.maino.evolve.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.graphics.Shape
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
        var mediumShape: Shape = RoundedCornerShape(0.dp)

        composeRule.setContent {
            EvolveTheme {
                val colorScheme = MaterialTheme.colorScheme
                val typography = MaterialTheme.typography
                val shapes = MaterialTheme.shapes
                SideEffect {
                    primary = colorScheme.primary
                    surface = colorScheme.surface
                    bodySmall = typography.bodySmall.fontSize
                    mediumShape = shapes.medium
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(EvolvePalette.brandPrimary, primary)
        assertEquals(EvolvePalette.surface, surface)
        assertEquals(EvolveTypeScale.body, bodySmall)
        assertEquals(RoundedCornerShape(12.dp), mediumShape)
    }
}
