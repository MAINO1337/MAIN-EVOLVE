package com.maino.evolve.ui

import android.Manifest
import android.content.Context
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.engine.ActionCapabilityRegistry
import com.maino.evolve.engine.CapabilityEnvironment
import com.maino.evolve.engine.CapabilityStatus
import com.maino.evolve.observer.UsageStatsObserver
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal

@Composable
fun ActionCapabilityPanel(observationEnabled: Boolean, onRequestShizukuPermission: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionRefreshKey by remember { mutableStateOf(0) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionRefreshKey++ }
    var shizukuState by remember { mutableStateOf(ShizukuTerminal().state()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                shizukuState = ShizukuTerminal().state()
                permissionRefreshKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val environment = remember(context, observationEnabled, shizukuState, permissionRefreshKey) {
        CapabilityEnvironment(
            apiLevel = android.os.Build.VERSION.SDK_INT,
            observationEnabled = observationEnabled,
            usageAccessGranted = UsageStatsObserver.hasUsageAccess(context),
            accessibilityServiceEnabled = isAccessibilityServiceEnabled(context),
            notificationListenerGranted = isNotificationListenerEnabled(context),
            notificationsPermissionGranted = android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            writeSettingsGranted = Settings.System.canWrite(context),
            shizukuSupported = shizukuState != ShizukuState.UNSUPPORTED,
            shizukuBinderAvailable = shizukuState == ShizukuState.READY ||
                shizukuState == ShizukuState.PERMISSION_REQUIRED,
            shizukuPermissionGranted = shizukuState == ShizukuState.READY,
            significantMotionSensorAvailable = sensorManager(context)
                ?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) != null,
            pickupSensorsAvailable = sensorManager(context)?.let { manager ->
                manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null &&
                    manager.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null
            } == true
        )
    }
    val capabilities = remember(environment) { ActionCapabilityRegistry.resolveAll(environment) }
    val attention = capabilities.filter {
        it.status == CapabilityStatus.USER_PERMISSION_REQUIRED ||
            it.status == CapabilityStatus.SYSTEM_UI_FALLBACK ||
            it.status == CapabilityStatus.UNSUPPORTED_BY_ANDROID
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text("ANDROID CAPABILITY READINESS", color = Color(0xFF39D5C8), fontSize = 11.sp)
            Text(
                "${capabilities.count { it.status == CapabilityStatus.READY }} ready · ${attention.size} require attention · ${capabilities.count { it.status == CapabilityStatus.SIMULATION_ONLY }} simulation-only",
                color = Color(0xFFD7E2E8),
                fontSize = 11.sp
            )
            attention.forEach { capability ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(capability.blockType.displayName, color = Color(0xFFD7E2E8), fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text(
                        when (capability.status) {
                            CapabilityStatus.USER_PERMISSION_REQUIRED -> "PERMISSION"
                            CapabilityStatus.SYSTEM_UI_FALLBACK -> "SYSTEM UI"
                            CapabilityStatus.UNSUPPORTED_BY_ANDROID -> "RESTRICTED"
                            else -> capability.status.name
                        },
                        color = when (capability.status) {
                            CapabilityStatus.UNSUPPORTED_BY_ANDROID -> Color(0xFFE6A0A0)
                            else -> Color(0xFFE6C27A)
                        },
                        fontSize = 9.sp
                    )
                }
                Text(capability.requiredUserAction ?: capability.reason, color = Color(0xFF91A3AE), fontSize = 9.sp)
            }
            if (shizukuState == ShizukuState.PERMISSION_REQUIRED) {
                OutlinedButton(
                    onClick = onRequestShizukuPermission,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("AUTHORIZE SHIZUKU") }
            }
            if (shizukuState == ShizukuState.NOT_RUNNING) {
                Text("Start Shizuku or Sui first; the app cannot start or authorize the service itself.", color = Color(0xFFE6C27A), fontSize = 9.sp)
            }
            if (shizukuState == ShizukuState.UNSUPPORTED) {
                Text("Installed Shizuku version is unsupported. Update Shizuku/Sui before using privileged commands.", color = Color(0xFFE6A0A0), fontSize = 9.sp)
            }
            if (!environment.accessibilityServiceEnabled) {
                OutlinedButton(
                    onClick = { openSystemSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("OPEN ACCESSIBILITY SETTINGS") }
            }
            if (!environment.usageAccessGranted) {
                OutlinedButton(
                    onClick = { openSystemSettings(context, Settings.ACTION_USAGE_ACCESS_SETTINGS) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("OPEN USAGE ACCESS SETTINGS") }
            }
            if (!environment.notificationListenerGranted) {
                OutlinedButton(
                    onClick = { openSystemSettings(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("OPEN NOTIFICATION ACCESS SETTINGS") }
            }
            if (android.os.Build.VERSION.SDK_INT >= 33 && !environment.notificationsPermissionGranted) {
                OutlinedButton(
                    onClick = { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("GRANT NOTIFICATION PERMISSION") }
            }
            if (!environment.writeSettingsGranted) {
                OutlinedButton(
                    onClick = {
                        openSystemSettings(
                            context,
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + context.packageName)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("OPEN MODIFY SYSTEM SETTINGS") }
            }
            Text(
                "Readiness is informational. Android permissions are never granted automatically, and a READY status does not bypass workflow approval.",
                color = Color(0xFF91A3AE),
                fontSize = 9.sp
            )
        }
    }
}

private fun sensorManager(context: Context): SensorManager? =
    context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

private fun isAccessibilityServiceEnabled(context: Context): Boolean =
    runCatching {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { service ->
            val info = service.resolveInfo?.serviceInfo
            info?.packageName == context.packageName &&
                info.name.endsWith(".accessibility.EvolveAccessibilityService")
        }
    }.getOrDefault(false)

private fun isNotificationListenerEnabled(context: Context): Boolean =
    runCatching {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }.getOrDefault(false)


private fun openSystemSettings(context: Context, action: String, data: Uri? = null) {
    val intent = Intent(action).apply {
        if (data != null) this.data = data
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
