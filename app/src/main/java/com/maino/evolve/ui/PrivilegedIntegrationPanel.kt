package com.maino.evolve.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.app.admin.DevicePolicyManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.terminal.ShizukuTerminal

private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val SHIZUKU_RELEASES = "https://github.com/RikkaApps/Shizuku/releases/latest"

@Composable
internal fun PrivilegedIntegrationPanel(
    shizukuTerminalState: String,
    onRequestShizukuPermission: () -> Unit
) {
    val context = LocalContext.current
    val devicePolicy = remember(context) {
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }
    val deviceOwner = remember(context) { devicePolicy.isDeviceOwnerApp(context.packageName) }
    val profileOwner = remember(context) { devicePolicy.isProfileOwnerApp(context.packageName) }
    val privilege = remember(shizukuTerminalState) {
        if (shizukuTerminalState == "READY") ShizukuTerminal().privilegeLabel() else "NOT CONNECTED"
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("PRIVILEGED INTEGRATION", color = Color(0xFF39D5C8), fontSize = 12.sp)
            Text("Privilege provider: $shizukuTerminalState · $privilege",
                color = if (shizukuTerminalState == "READY") Color(0xFF8DE6C5) else Color(0xFFE6C27A),
                fontSize = 11.sp)
            Text("Device Owner: " + if (deviceOwner) "ACTIVE" else "NOT PROVISIONED",
                color = if (deviceOwner) Color(0xFF8DE6C5) else Color(0xFF91A3AE), fontSize = 11.sp)
            Text("Managed profile: " + if (profileOwner) "ACTIVE" else "NOT ACTIVE",
                color = Color(0xFF91A3AE), fontSize = 11.sp)
            Text(
                "Shizuku gives EVOLVE a user-authorised shell bridge. Its actual authority is the connected Shizuku service (ADB shell or root); it does not turn EVOLVE into a system app.",
                color = Color(0xFF91A3AE), fontSize = 10.sp
            )
            when (shizukuTerminalState) {
                "READY" -> Text("Shizuku permission granted. The connected service is ready for supported operations.",
                    color = Color(0xFF8DE6C5), fontSize = 11.sp)
                "PERMISSION_REQUIRED" -> Button(onClick = onRequestShizukuPermission, modifier = Modifier.fillMaxWidth()) {
                    Text("GRANT SHIZUKU ACCESS")
                }
                "NOT_RUNNING" -> Text("Start Shizuku, then return here. EVOLVE refreshes the connection when it resumes.",
                    color = Color(0xFFE6C27A), fontSize = 11.sp)
                else -> Text("This Shizuku service version is not supported.", color = Color(0xFFE6C27A), fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { launchShizuku(context) }, modifier = Modifier.weight(1f)) {
                    Text("OPEN SHIZUKU")
                }
                OutlinedButton(onClick = { openDeveloperSettings(context) }, modifier = Modifier.weight(1f)) {
                    Text("ADB SETTINGS")
                }
            }
            OutlinedButton(onClick = { openShizukuDownload(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("SHIZUKU DOWNLOAD / SETUP")
            }
            Text(
                "ADB setup: enable Developer Options and Wireless debugging, pair Shizuku using Android's pairing code, start its service, then return and grant EVOLVE access. On Android 11+, this can be done on-device. The app cannot silently start or approve Shizuku.",
                color = Color(0xFF91A3AE), fontSize = 10.sp
            )
            Text(
                "Device Owner is a separate managed-device provisioning mode. Android normally requires provisioning during initial device setup; enabling it later may require a factory reset. EVOLVE only reports the current owner state and will not attempt destructive provisioning.",
                color = Color(0xFF91A3AE), fontSize = 10.sp
            )
        }
    }
}

private fun launchShizuku(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    if (launch != null) {
        context.startActivity(launch)
    } else {
        openShizukuDownload(context)
    }
}

private fun openDeveloperSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
}

private fun openShizukuDownload(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { openDeveloperSettings(context) }
}
