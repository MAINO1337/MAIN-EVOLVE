package com.maino.evolve.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
fun ActionCapabilityPanel(observationEnabled: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var shizukuState by remember { mutableStateOf(ShizukuTerminal().state()) }
    var permissionRefreshKey by remember { mutableStateOf(0) }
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
            notificationListenerGranted = isNotificationListenerEnabled(context),
            notificationsPermissionGranted = android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            writeSettingsGranted = Settings.System.canWrite(context),
            shizukuBinderAvailable = shizukuState == ShizukuState.READY ||
                shizukuState == ShizukuState.PERMISSION_REQUIRED,
            shizukuPermissionGranted = shizukuState == ShizukuState.READY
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
            Text(
                "Readiness is informational. Android permissions are never granted automatically, and a READY status does not bypass workflow approval.",
                color = Color(0xFF91A3AE),
                fontSize = 9.sp
            )
        }
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean =
    runCatching {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }.getOrDefault(false)
