package com.maino.evolve.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Shared semantic palette for the dashboard and Automation Studio.
 * Keep status colors separate from the Material color roles so warning/success
 * states remain explicit and consistent across both destinations.
 */
object EvolvePalette {
    val brandPrimary = Color(0xFF39D5C8)
    val info = Color(0xFF64B5F6)
    val background = Color(0xFF080D12)
    val surface = Color(0xFF101820)
    val surfaceElevated = Color(0xFF101E27)
    val surfaceOpportunity = Color(0xFF10212A)
    val surfaceInset = Color(0xFF0B1117)
    val surfaceCard = Color(0xFF111B23)
    val textPrimary = Color(0xFFD7E2E8)
    val textSecondary = Color(0xFF91A3AE)
    val textMuted = Color(0xFF82949F)
    val textSubtle = Color(0xFF7E9AA8)
    val success = Color(0xFF8DE6C5)
    val warning = Color(0xFFE6C27A)
    val error = Color(0xFFFF8A80)
}

/** Centralized small-text scale used by dense diagnostic and workflow surfaces. */
object EvolveTypeScale {
    val micro = 9.sp
    val caption = 10.sp
    val small = 11.sp
    val body = 12.sp
    val bodyEmphasis = 13.sp
}

private val EvolveColorScheme = darkColorScheme(
    primary = EvolvePalette.brandPrimary,
    secondary = EvolvePalette.info,
    background = EvolvePalette.background,
    surface = EvolvePalette.surface,
    surfaceVariant = EvolvePalette.surfaceCard,
    onPrimary = EvolvePalette.background,
    onSecondary = EvolvePalette.background,
    onBackground = EvolvePalette.textPrimary,
    onSurface = EvolvePalette.textPrimary,
    onSurfaceVariant = EvolvePalette.textSecondary,
    error = EvolvePalette.error,
    onError = EvolvePalette.background,
    outline = EvolvePalette.textMuted
)

private val DefaultTypography = Typography()
private val EvolveTypography = DefaultTypography.copy(
    headlineSmall = DefaultTypography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = DefaultTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = DefaultTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodySmall = DefaultTypography.bodySmall.copy(fontSize = EvolveTypeScale.body),
    labelSmall = DefaultTypography.labelSmall.copy(fontSize = EvolveTypeScale.caption)
)

private val EvolveShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp)
)

@Composable
fun EvolveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EvolveColorScheme,
        typography = EvolveTypography,
        shapes = EvolveShapes,
        content = content
    )
}
