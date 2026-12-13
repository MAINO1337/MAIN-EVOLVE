package com.maino.evolve.optimizer

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.os.Environment
import androidx.core.content.ContextCompat

class AndroidDeviceHealthReader(private val context: Context) {
    fun read(): DeviceHealthSnapshot {
        val app = context.applicationContext
        val batteryManager = app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPercent = batteryManager
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        val batteryIntent = ContextCompat.registerReceiver(
            app, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val isCharging = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 } ?: false
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val stat = StatFs(Environment.getDataDirectory().absolutePath)
        val total = stat.totalBytes.coerceAtLeast(0L)
        val free = stat.availableBytes.coerceAtLeast(0L)
        return DeviceHealthSnapshot(
            batteryPercent = batteryPercent,
            storageFreeBytes = free,
            storageTotalBytes = total,
            isPowerSaveMode = powerManager?.isPowerSaveMode ?: false,
            isCharging = isCharging,
            screenTimeoutMillis = runCatching {
                Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
            }.getOrNull()
        )
    }
}

/** Persists independent user switches. Automatic mode is off until the user explicitly enables it. */
class OptimizerPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "maino_optimizer_preferences", Context.MODE_PRIVATE
    )

    fun load(): List<OptimizationPreference> = OptimizationId.entries.map { id ->
        OptimizationPreference(
            id = id,
            enabled = preferences.getBoolean(key(id, "enabled"), true),
            automatic = preferences.getBoolean(key(id, "automatic"), false)
        )
    }

    fun setEnabled(id: OptimizationId, enabled: Boolean) {
        preferences.edit().putBoolean(key(id, "enabled"), enabled).apply()
    }

    fun setAutomatic(id: OptimizationId, automatic: Boolean) {
        preferences.edit().putBoolean(key(id, "automatic"), automatic).apply()
    }

    private fun key(id: OptimizationId, suffix: String) = "${id.name.lowercase()}_$suffix"
}
