package com.maino.evolve.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import com.maino.evolve.observer.UsageStatsObserver

private data class SystemAccessItem(
    val title: String,
    val detail: String,
    val granted: Boolean,
    val action: () -> Unit
)

@Composable
fun SystemAccessReadinessPanel() {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { refresh++ }
        }
        val filter = android.content.IntentFilter(Intent.ACTION_USER_PRESENT)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("DEPRECATION") context.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val items = remember(refresh) {
        val packageUri = Uri.parse("package:" + context.packageName)
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val accessibility = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { it.equals(context.packageName + "/com.maino.evolve.accessibility.EvolveAccessibilityService", true) }
        val notificationPermission = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        listOf(
            SystemAccessItem("Usage Access", "App-usage observation and foreground app learning", UsageStatsObserver.hasUsageAccess(context)) {
                context.openSystemSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            },
            SystemAccessItem("Battery optimisation exemption", "Improves background reliability; Android may still restrict services", power.isIgnoringBatteryOptimizations(context.packageName)) {
                context.openSystemSettings(if (Build.VERSION.SDK_INT >= 23) Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS else Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, packageUri)
            },
            SystemAccessItem("Accessibility service", "Optional UI automation bridge; explicitly enabled by the device owner", accessibility) {
                context.openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            },
            SystemAccessItem("Notifications", "Persistent automation and service status notifications", notificationPermission) {
                context.openSystemSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS, packageUri)
            },
            SystemAccessItem("Display over other apps", "Only needed for future floating controls", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)) {
                context.openSystemSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
            },
            SystemAccessItem("Modify system settings", "Required only for supported brightness or system-setting controls", Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(context)) {
                context.openSystemSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri)
            },
            SystemAccessItem("Exact alarms", "Precise scheduled triggers where Android permits them", Build.VERSION.SDK_INT < 31 || context.getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()) {
                if (Build.VERSION.SDK_INT >= 31) context.openSystemSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
            },
            SystemAccessItem("Notification listener", "Optional notification-event triggers; grants access to notification content", Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty().contains(context.packageName)) {
                context.openSystemSettings("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
            }
        )
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Text("SYSTEM PERMISSIONS MANAGER", color = Color(0xFF39D5C8), style = MaterialTheme.typography.titleSmall)
            Text("Live status of supported Android access. Android controls approval; MAINO EVOLVE verifies each grant when the app resumes.", color = Color(0xFF91A3AE), fontSize = 10.sp)
            items.forEach { item ->
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text((if (item.granted) "● " else "○ ") + item.title, color = if (item.granted) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 12.sp)
                        Text(item.detail, color = Color(0xFF91A3AE), fontSize = 9.sp)
                    }
                    if (!item.granted) OutlinedButton(onClick = item.action) { Text("OPEN", fontSize = 9.sp) }
                }
            }
        }
    }
}

private fun Context.openSystemSettings(action: String, data: Uri? = null) {
    runCatching {
        startActivity(Intent(action).apply {
            if (data != null) this.data = data
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.onFailure {
        runCatching { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
