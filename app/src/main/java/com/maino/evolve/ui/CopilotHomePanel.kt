package com.maino.evolve.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CopilotHomePanel(
    observationEnabled: Boolean,
    onObservationToggle: (Boolean) -> Unit,
    appUsageAccessGranted: Boolean,
    onEnableAppAwareness: () -> Unit,
    workflowCount: Int,
    patternCount: Int,
    onOpenStudio: () -> Unit,
    onEvolve: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "copilot-orb")
    val glow by transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
        label = "orb-glow"
    )
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF211C4B), Color(0xFF35245F), Color(0xFF142D4B))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(28.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(66.dp).alpha(glow)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFFB9A7FF), Color(0xFF68E5D0).copy(alpha = 0.28f), Color.Transparent)
                        ),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(32.dp).background(
                        Brush.linearGradient(listOf(Color(0xFFD8C8FF), Color(0xFF7BE7D4))),
                        CircleShape
                    )
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("MAINO EVOLVE", color = Color.White, fontSize = 19.sp)
                Text("YOUR AUTONOMOUS COPILOT", color = Color(0xFFC9C1F5), fontSize = 9.sp, letterSpacing = 1.4.sp)
            }
            Surface(
                color = if (observationEnabled) Color(0xFF3AC9A5).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.09f),
                shape = CircleShape
            ) {
                Text(
                    if (observationEnabled) "● WORKING" else "○ STANDBY",
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = if (observationEnabled) Color(0xFF9CF3D8) else Color(0xFFE1DDF7),
                    fontSize = 9.sp
                )
            }
        }
        Text(
            if (observationEnabled) "I'm observing permitted device signals and learning useful routines."
            else "Ready to learn your routines, protect your device and automate repetitive tasks.",
            color = Color(0xFFE4E0F6), fontSize = 12.sp
        )
        if (appUsageAccessGranted) {
            Text("APP AWARENESS CONNECTED", color = Color(0xFF9CE9DA), fontSize = 9.sp)
        } else {
            TextButton(onClick = onEnableAppAwareness, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
                Text("ENABLE APP AWARENESS  →", color = Color(0xFFE4C987), fontSize = 9.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill("PATTERNS", patternCount.toString(), Modifier.weight(1f))
            StatusPill("WORKFLOWS", workflowCount.toString(), Modifier.weight(1f))
            StatusPill("MODE", if (observationEnabled) "ACTIVE" else "READY", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { onObservationToggle(!observationEnabled) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFF8C7AD8).copy(alpha = 0.28f),
                    contentColor = Color.White
                )
            ) { Text(if (observationEnabled) "PAUSE AI" else "ACTIVATE AI", fontSize = 10.sp) }
            FilledTonalButton(
                onClick = onOpenStudio,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFF75DCCB).copy(alpha = 0.20f),
                    contentColor = Color.White
                )
            ) { Text("BUILD FLOW", fontSize = 10.sp) }
            FilledTonalButton(
                onClick = onEvolve,
                modifier = Modifier.weight(1f),
                enabled = workflowCount > 0,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFFE4C987).copy(alpha = 0.18f),
                    contentColor = Color.White
                )
            ) { Text("EVOLVE", fontSize = 10.sp) }
        }
    }
}

@Composable
private fun StatusPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color.White.copy(alpha = 0.075f),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, color = Color(0xFFB8B0DE), fontSize = 8.sp)
            Text(value, color = Color.White, fontSize = 13.sp)
        }
    }
}
