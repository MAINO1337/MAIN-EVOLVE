package com.maino.evolve.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.terminal.RishBridge
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.ShellCommandPolicy
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Routes supported actions to Android APIs, the user-enabled Accessibility service,
 * or Shizuku's explicit read-only command allow-list. Unsupported privileged changes
 * are reported rather than silently downgraded.
 */
class AndroidWorkflowActionDispatcher(
    context: Context,
    private val onLog: (String) -> Unit = {}
) : WorkflowActionDispatcher {
    private val app = context.applicationContext
    private val accessibility = AccessibilityWorkflowActionDispatcher()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun dispatch(node: AutomationNode): WorkflowActionOutcome {
        return when (node.type) {
            AutomationBlockType.LOG_EVENT -> {
                val message = node.config["message"] ?: node.title
                onLog(message)
                WorkflowActionOutcome(true, "Recorded workflow event.")
            }
            AutomationBlockType.SHOW_TOAST -> {
                val message = node.config["message"].orEmpty()
                mainHandler.post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
                WorkflowActionOutcome(true, "Toast queued on Android main thread.")
            }
            AutomationBlockType.OPEN_APP -> openApp(node)
            AutomationBlockType.SHOW_NOTIFICATION -> showNotification(node)
            AutomationBlockType.SHELL_COMMAND -> runShizukuCommand(node.config["command"].orEmpty())
            AutomationBlockType.SET_WIFI_STATE -> openConnectivityPanel(
                "Android restricts third-party Wi-Fi state changes on this OS version; the system connectivity panel was opened."
            )
            AutomationBlockType.SET_BLUETOOTH_STATE -> WorkflowActionOutcome(
                false, "Android restricts third-party Bluetooth toggling for this app target; use the system Bluetooth controls."
            )
            AutomationBlockType.SET_AIRPLANE_MODE_STATE -> WorkflowActionOutcome(
                false, "Android does not permit ordinary apps to toggle airplane mode. A system-controlled setting action is required."
            )
            AutomationBlockType.WAIT -> wait(node)
            AutomationBlockType.APP_KILL -> WorkflowActionOutcome(
                false, "Android does not allow an ordinary app to force-stop another package."
            )
            else -> accessibility.dispatch(node)
        }
    }

    private fun openApp(node: AutomationNode): WorkflowActionOutcome {
        val packageName = node.config["packageName"].orEmpty()
        val rawClassName = node.config["className"].orEmpty()
        val className = when {
            rawClassName.isBlank() -> ""
            packageName.isBlank() -> return WorkflowActionOutcome(false, "An explicit activity class requires packageName.")
            rawClassName.startsWith(".") -> packageName + rawClassName
            '.' !in rawClassName -> "$packageName.$rawClassName"
            else -> rawClassName
        }
        val action = node.config["intentAction"].orEmpty()
        val intent = when {
            className.isNotBlank() -> Intent(action.takeIf { it.isNotBlank() }).setClassName(packageName, className)
            packageName.isNotBlank() && action.isBlank() -> app.packageManager.getLaunchIntentForPackage(packageName)
                ?: return WorkflowActionOutcome(false, "No launchable activity found for $packageName.")
            action.isNotBlank() -> Intent(action).apply { if (packageName.isNotBlank()) setPackage(packageName) }
            else -> return WorkflowActionOutcome(false, "OPEN_APP requires a package, activity class, or intent action.")
        }
        val dataUri = node.config["dataUri"].orEmpty()
        val mimeType = node.config["mimeType"].orEmpty()
        if (dataUri.isNotBlank() && mimeType.isNotBlank()) intent.setDataAndType(Uri.parse(dataUri), mimeType)
        else if (dataUri.isNotBlank()) intent.data = Uri.parse(dataUri)
        else if (mimeType.isNotBlank()) intent.type = mimeType
        val categories = node.config["categoriesJson"].orEmpty()
        if (categories.isNotBlank()) {
            val values = JSONArray(categories)
            for (index in 0 until values.length()) {
                val category = values.optString(index).takeIf { it.isNotBlank() }
                    ?: return WorkflowActionOutcome(false, "Intent category at index $index is invalid.")
                intent.addCategory(category)
            }
        }
        val extras = node.config["extrasJson"].orEmpty()
        if (extras.isNotBlank()) {
            val bundle = runCatching { jsonExtrasToBundle(JSONObject(extras)) }.getOrElse {
                return WorkflowActionOutcome(false, "Intent extras are invalid or unsupported: ${it.message}")
            }
            intent.putExtras(bundle)
        }
        val importedFlags = node.config["intentFlags"]?.let { raw ->
            raw.toLongOrNull() ?: raw.removePrefix("0x").removePrefix("0X").toLongOrNull(16)
        }
        if (importedFlags != null) {
            if (importedFlags !in 0L..0xFFFFFFFFL) return WorkflowActionOutcome(false, "Intent flags are outside the supported 32-bit range.")
            intent.addFlags(importedFlags.toInt())
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            app.startActivity(intent)
            WorkflowActionOutcome(true, "Started Android intent for ${packageName.ifBlank { action }}.")
        } catch (error: Exception) {
            WorkflowActionOutcome(false, "Could not start Android intent: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun jsonExtrasToBundle(values: JSONObject): Bundle {
        val bundle = Bundle()
        val keys = values.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = values.get(key)) {
                JSONObject.NULL -> bundle.putString(key, null)
                is String -> bundle.putString(key, value)
                is Boolean -> bundle.putBoolean(key, value)
                is Int -> bundle.putInt(key, value)
                is Long -> bundle.putLong(key, value)
                is Double -> bundle.putDouble(key, value)
                is JSONObject -> bundle.putBundle(key, jsonExtrasToBundle(value))
                is JSONArray -> {
                    val items = (0 until value.length()).map { value.get(it) }
                    when {
                        items.all { it is String } -> bundle.putStringArrayList(key, ArrayList(items.map { it as String }))
                        items.all { it is Boolean } -> bundle.putBooleanArray(key, BooleanArray(items.size) { items[it] as Boolean })
                        items.all { it is Number } -> bundle.putDoubleArray(key, DoubleArray(items.size) { (items[it] as Number).toDouble() })
                        items.isEmpty() -> bundle.putStringArrayList(key, arrayListOf())
                        else -> throw IllegalArgumentException("Mixed or nested array values for '$key' are not supported.")
                    }
                }
                else -> throw IllegalArgumentException("Unsupported value type for '$key'.")
            }
        }
        return bundle
    }

    private fun showNotification(node: AutomationNode): WorkflowActionOutcome {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return WorkflowActionOutcome(false, "Notification permission is not granted.")
        val manager = app.getSystemService(NotificationManager::class.java)
            ?: return WorkflowActionOutcome(false, "NotificationManager is unavailable.")
        val channelId = "workflow_actions"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "Workflow actions", NotificationManager.IMPORTANCE_DEFAULT
            ))
        }
        val title = node.config["title"] ?: "MAINO EVOLVE"
        val message = node.config["message"].orEmpty()
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(app, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(app)
        }.setContentTitle(title).setContentText(message)
            .setSmallIcon(android.R.drawable.ic_dialog_info).build()
        return try {
            manager.notify(node.id.hashCode(), notification)
            WorkflowActionOutcome(true, "Android notification posted.")
        } catch (error: SecurityException) {
            WorkflowActionOutcome(false, "Android blocked notification: ${error.message}")
        }
    }

    private fun runShizukuCommand(command: String): WorkflowActionOutcome {
        val safe = ShellCommandPolicy.validate(command)
            ?: return WorkflowActionOutcome(false, "Command is not in the approved read-only Shizuku allow-list.")
        if (ShizukuTerminal().state() != ShizukuState.READY || !RishBridge.isReady(app)) {
            return WorkflowActionOutcome(false, "Shizuku permission or Rish runtime is unavailable.")
        }
        val result = runCatching {
            runBlocking(Dispatchers.IO) { RishBridge.run(app, safe) }.getOrThrow()
        }.getOrElse {
            return WorkflowActionOutcome(false, "Shizuku command failed: ${it.message ?: it.javaClass.simpleName}")
        }
        return WorkflowActionOutcome(
            result.exitCode == 0,
            "Shizuku exit=${result.exitCode}; ${result.output.take(1_000)}"
        )
    }

    private fun openConnectivityPanel(message: String): WorkflowActionOutcome = try {
        val intent = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        WorkflowActionOutcome(false, message)
    } catch (error: Exception) {
        WorkflowActionOutcome(false, "Could not open connectivity controls: ${error.message}")
    }

    private fun wait(node: AutomationNode): WorkflowActionOutcome {
        val millis = (node.config["durationMs"]?.toLongOrNull() ?: 0L)
            .coerceIn(0L, 60_000L)
        if (millis == 0L) return WorkflowActionOutcome(true, "No delay configured.")
        return try {
            Thread.sleep(millis)
            WorkflowActionOutcome(true, "Waited ${millis} ms.")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            WorkflowActionOutcome(false, "Wait was interrupted.")
        }
    }
}
