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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ShizukuAccessGate(
    state: String,
    onLaunchShizuku: () -> Unit,
    onRequestPermission: () -> Unit
) {
    val status = when (state) {
        "READY" -> "AUTHORISED"
        "PERMISSION_REQUIRED" -> "SERVICE RUNNING — AUTHORISATION REQUIRED"
        "UNSUPPORTED" -> "UNSUPPORTED SHIZUKU VERSION"
        else -> "SHIZUKU SERVICE NOT RUNNING"
    }
    val explanation = when (state) {
        "PERMISSION_REQUIRED" ->
            "Shizuku is running, but MAINO EVOLVE has not been authorised. Grant the app permission in Shizuku to continue."
        "UNSUPPORTED" ->
            "The installed Shizuku service is too old for this integration. Update Shizuku, restart its service, then return here."
        else ->
            "Shizuku is a required system bridge for MAINO EVOLVE. Start the Shizuku service, then return to this screen. The app remains locked until the service is available and permission is granted."
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("MAINO EVOLVE", style = MaterialTheme.typography.headlineMedium)
        Text("SYSTEM ACCESS GATE", color = Color(0xFF39D5C8), fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("SHIZUKU: $status", color = Color(0xFFFFB74D), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Text(explanation, color = Color(0xFFD7E2E8), fontSize = 13.sp)
                Spacer(Modifier.height(16.dp))
                Text(
                    "Shizuku is not root. It provides the ADB-level service identity and permissions available on this device.",
                    color = Color(0xFF91A3AE),
                    fontSize = 11.sp
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onLaunchShizuku,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("OPEN SHIZUKU")
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onRequestPermission,
            modifier = Modifier.fillMaxWidth(),
            enabled = state == "PERMISSION_REQUIRED"
        ) {
            Text("AUTHORISE MAINO EVOLVE")
        }
    }
}
