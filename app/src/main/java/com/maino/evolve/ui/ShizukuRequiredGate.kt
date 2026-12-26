package com.maino.evolve.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Full-capability MAINO EVOLVE requires an authorised Shizuku service.
 * This gate keeps setup and diagnostics available but does not expose automation as operational.
 */
@Composable
fun ShizukuRequiredGate(
    state: String,
    onRequestPermission: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("MAINO EVOLVE", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF39D5C8))
        Spacer(Modifier.height(18.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("PRIVILEGED SERVICE REQUIRED", color = Color(0xFFE6C27A), fontWeight = FontWeight.Bold)
                Text("Full-capability mode is locked until Shizuku is running and MAINO EVOLVE is authorised.")
                Text("SERVICE STATUS: $state", color = Color(0xFF39D5C8))
                Text("Shizuku supplies an ADB/shell-level service when started through the supported setup path. It is not root, and Android may still deny individual operations.")
                if (state == "PERMISSION_REQUIRED") {
                    Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) {
                        Text("AUTHORISE MAINO EVOLVE")
                    }
                }
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                    Text("CHECK SHIZUKU AGAIN")
                }
                Text(
                    "Start Shizuku from its companion app, then return here. Automation remains locked until the service reports READY.",
                    color = Color(0xFF91A3AE),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
