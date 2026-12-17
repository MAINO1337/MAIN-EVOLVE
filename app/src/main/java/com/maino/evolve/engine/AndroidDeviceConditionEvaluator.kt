package com.maino.evolve.engine

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import android.app.UiModeManager
import android.provider.Settings
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.observer.UsageStatsObserver
import java.time.LocalTime
import java.time.format.DateTimeParseException

/** Reads live Android state. Missing permissions or unavailable APIs evaluate false, never guessed true. */
class AndroidDeviceConditionEvaluator(context: Context) : WorkflowConditionEvaluator {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val usage = app.getSystemService(UsageStatsManager::class.java)

    override fun evaluate(node: AutomationNode, variables: Map<String, String>): Boolean {
        val expression = node.config["expression"]?.lowercase()?.takeIf { it.isNotBlank() } ?: when (node.type) {
            AutomationBlockType.CHECK_NETWORK -> "networkavailable"
            AutomationBlockType.CHECK_BATTERY -> "batterylevel"
            AutomationBlockType.CHECK_CHARGING -> "batterycharging"
            AutomationBlockType.CHECK_WIFI_SSID -> "wificonnected"
            AutomationBlockType.CHECK_TIME_RANGE -> "timerange"
            else -> ""
        }
        return try {
            when (expression) {
                "network", "networkavailable", "check_network" -> {
                    val manager = connectivity ?: return false
                    val network = manager.activeNetwork ?: return false
                    manager.getNetworkCapabilities(network)
                        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                }
                "wifi", "wifienabled" -> wifi?.isWifiEnabled == true
                "wificonnected", "check_wifi_ssid" -> {
                    val manager = connectivity ?: return false
                    val network = manager.activeNetwork ?: return false
                    val caps = manager.getNetworkCapabilities(network)
                    val connected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                    val expected = node.config["ssid"]?.trim()?.trim('"').orEmpty()
                    if (expected.isBlank()) connected
                    else connected && wifi?.connectionInfo?.ssid?.trim('"') == expected
                }
                "charging", "batterycharging", "check_charging" -> isCharging()
                "battery", "batterylevel", "check_battery" -> {
                    val level = batteryPercent() ?: return false
                    val min = node.config["minLevel"]?.toDoubleOrNull()
                        ?: node.config["thresholdPercent"]?.toDoubleOrNull() ?: 0.0
                    val max = node.config["maxLevel"]?.toDoubleOrNull() ?: 100.0
                    level.toDouble() in min..max
                }
                "appinstalled" -> {
                    val pkg = node.config["packageName"].orEmpty()
                    if (pkg.isBlank()) false else try {
                        @Suppress("DEPRECATION")
                        app.packageManager.getPackageInfo(pkg, 0)
                        true
                    } catch (_: Exception) { false }
                }
                "appforeground" -> isPackageForeground(node.config["packageName"].orEmpty())
                "airplanemodeenabled" -> Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
                "bluetoothenabled" -> BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
                "devicedocked" -> {
                    val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_DOCK_EVENT))
                    (intent?.getIntExtra(Intent.EXTRA_DOCK_STATE, Intent.EXTRA_DOCK_STATE_UNDOCKED)
                        ?: Intent.EXTRA_DOCK_STATE_UNDOCKED) != Intent.EXTRA_DOCK_STATE_UNDOCKED
                }
                "screenbrightness" -> {
                    val value = Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                    val min = node.config["minLevel"]?.toDoubleOrNull() ?: 0.0
                    val max = node.config["maxLevel"]?.toDoubleOrNull() ?: 255.0
                    value >= 0 && value.toDouble() in min..max
                }
                "carmodeenabled" -> app.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_CAR
                "screeninteractive" -> app.getSystemService(PowerManager::class.java)?.isInteractive == true
                "timerange", "check_time_range" -> inTimeRange(
                    node.config["start"] ?: node.config["startTime"],
                    node.config["end"] ?: node.config["endTime"]
                )
                else -> when (node.config["expressionTypeId"]) {
                    "1" -> expression.equals("true", ignoreCase = true)
                    "104" -> expression.toDoubleOrNull()?.let { it != 0.0 } == true
                    "102" -> variables[expression]?.equals("true", ignoreCase = true) == true
                    else -> expression.equals("true", ignoreCase = true) ||
                        (!expression.equals("false", ignoreCase = true) &&
                            variables[expression]?.equals("true", ignoreCase = true) == true)
                }
            }
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun isCharging(): Boolean {
        val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun batteryPercent(): Int? {
        val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) level * 100 / scale else null
    }

    private fun isPackageForeground(packageName: String): Boolean {
        if (packageName.isBlank() || !UsageStatsObserver.hasUsageAccess(app)) return false
        val manager = usage ?: return false
        val now = System.currentTimeMillis()
        val events = manager.queryEvents(now - 30_000L, now) ?: return false
        val event = UsageEvents.Event()
        var foreground = false
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.packageName == packageName) {
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> foreground = true
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> foreground = false
                }
            }
        }
        return foreground
    }

    private fun inTimeRange(startText: String?, endText: String?): Boolean {
        if (startText.isNullOrBlank() || endText.isNullOrBlank()) return false
        return try {
            val now = LocalTime.now()
            val start = LocalTime.parse(startText)
            val end = LocalTime.parse(endText)
            if (start <= end) now >= start && now <= end else now >= start || now <= end
        } catch (_: DateTimeParseException) { false }
    }
}
