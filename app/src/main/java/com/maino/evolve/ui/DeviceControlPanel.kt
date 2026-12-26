package com.maino.evolve.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable

@Composable
fun DeviceControlPanel(
    wifiState: String,
    bluetoothState: String,
    output: String,
    screenBrightness: String,
    onRefresh: () -> Unit,
    onWifiEnable: () -> Unit,
    onWifiDisable: () -> Unit,
    onBluetoothEnable: () -> Unit,
    onBluetoothDisable: () -> Unit,
    onReadBrightness: () -> Unit,
    shizukuState: String,
    onRequestShizukuPermission: () -> Unit,
    onRetryShizuku: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("DEVICE CONTROL ENGINE", color = Color(0xFF39D5C8), fontSize = 12.sp)
            Text("SHIZUKU: $shizukuState", color = if (shizukuState == "READY") Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
            if (shizukuState != "READY") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRequestShizukuPermission, enabled = shizukuState == "PERMISSION_REQUIRED") { Text("AUTHORISE") }
                    Button(onClick = onRetryShizuku) { Text("CHECK AGAIN") }
                }
            }
                    Text("Shizuku UserService • verified operations", color = Color(0xFF91A3AE), fontSize = 10.sp)
                }
                Button(onClick = onRefresh) { Text("REFRESH") }
            }
            Text("WI-FI: $wifiState", color = if (wifiState == "ENABLED") Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onWifiEnable, modifier = Modifier.weight(1f), enabled = shizukuState == "READY" && wifiState != "ENABLED") { Text("ENABLE WI-FI") }
                Button(onClick = onWifiDisable, modifier = Modifier.weight(1f), enabled = shizukuState == "READY" && wifiState != "DISABLED") { Text("DISABLE WI-FI") }
            }
            Text("BLUETOOTH: $bluetoothState", color = if (bluetoothState == "ENABLED") Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onBluetoothEnable, modifier = Modifier.weight(1f), enabled = shizukuState == "READY" && bluetoothState != "ENABLED") { Text("ENABLE BT") }
                Button(onClick = onBluetoothDisable, modifier = Modifier.weight(1f), enabled = shizukuState == "READY" && bluetoothState != "DISABLED") { Text("DISABLE BT") }
            }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("SCREEN BRIGHTNESS SETTING: $screenBrightness", color = Color(0xFFD7E2E8), fontSize = 11.sp)
                Button(onClick = onReadBrightness, enabled = shizukuState == "READY") { Text("READ") }
            }
            Text(output, color = Color(0xFF91A3AE), fontSize = 10.sp, style = MaterialTheme.typography.bodySmall)
            Text("Operations run with the current Shizuku identity. Unsupported device or Android combinations are reported rather than treated as successful.", color = Color(0xFF82949F), fontSize = 10.sp)
        }
    }
}
