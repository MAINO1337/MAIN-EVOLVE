package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.optimizer.DeviceHealthSnapshot
import com.maino.evolve.optimizer.OptimizationPreference
import com.maino.evolve.optimizer.PhoneOptimizerEngine
import com.maino.evolve.optimizer.OptimizationId

@Composable
fun PhoneOptimizerPanel(
    snapshot: DeviceHealthSnapshot?,
    preferences: List<OptimizationPreference>,
    onPreferenceChanged: (OptimizationPreference) -> Unit,
    onOpenSettings: (String) -> Unit,
    writeSettingsAccessGranted: Boolean,
    onRequestWriteSettings: () -> Unit,
    onApplyScreenTimeout: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val recommendations = remember(snapshot, preferences) {
        snapshot?.let { PhoneOptimizerEngine().analyse(it, preferences) }.orEmpty()
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.075f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("DEVICE OPTIMIZER", color = Color(0xFFD6C8FF), fontSize = 12.sp)
                    Text(
                        if (snapshot == null) "Device health unavailable"
                        else "${recommendations.size} recommendations • ${preferences.count { it.enabled }} controls enabled",
                        color = Color(0xFFB9B5D4), fontSize = 10.sp
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "LESS" else "MANAGE", color = Color(0xFF9CE9DA), fontSize = 10.sp)
                }
            }
            if (recommendations.isNotEmpty()) {
                recommendations.take(2).forEach { recommendation ->
                    Text("• ${recommendation.title}", color = Color.White, fontSize = 11.sp)
                }
            } else if (snapshot != null) {
                Text("No priority issues detected from available signals.", color = Color(0xFF9CE9DA), fontSize = 11.sp)
            }
            if (expanded) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                preferences.forEach { preference ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(
                            preference.id.name.lowercase().replace('_', ' '),
                            Modifier.weight(1f), color = Color(0xFFE5E1F6), fontSize = 11.sp
                        )
                        Switch(
                            checked = preference.enabled,
                            onCheckedChange = { onPreferenceChanged(preference.copy(enabled = it)) }
                        )
                    }
                    if (preference.id == OptimizationId.SCREEN_TIMEOUT && preference.enabled) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text("AUTO ADAPT TIMEOUT", color = Color(0xFFB9B5D4), fontSize = 9.sp)
                            Switch(
                                checked = preference.automatic,
                                onCheckedChange = { onPreferenceChanged(preference.copy(automatic = it)) }
                            )
                        }
                        OutlinedButton(
                            onClick = if (writeSettingsAccessGranted) onApplyScreenTimeout else onRequestWriteSettings,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (writeSettingsAccessGranted) "APPLY OPTIMAL SCREEN TIMEOUT"
                                else "ALLOW SYSTEM SETTINGS ACCESS",
                                fontSize = 9.sp
                            )
                        }
                    }
                }
                recommendations.forEach { recommendation ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(recommendation.reason, Modifier.weight(1f), color = Color(0xFFB9B5D4), fontSize = 10.sp)
                        TextButton(onClick = { onOpenSettings(recommendation.settingsAction) }) {
                            Text("REVIEW", color = Color(0xFF9CE9DA), fontSize = 9.sp)
                        }
                    }
                }
                Text(
                    "Protected settings are changed in Android Settings. EVOLVE never pretends a recommendation has already been applied.",
                    color = Color(0xFF9C98B8), fontSize = 9.sp
                )
            }
        }
    }
}
