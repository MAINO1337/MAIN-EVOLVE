package com.maino.evolve.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.content.Context
import android.content.ComponentName
import android.graphics.Rect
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
) : ContextualWorkflowActionDispatcher, ApprovalAwareWorkflowActionDispatcher {
    private val app = context.applicationContext
    private val accessibility = AccessibilityWorkflowActionDispatcher()
    private val uiActions = NexFlowUiActionDispatcher()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun dispatch(node: AutomationNode): WorkflowActionOutcome = dispatch(node, emptyMap())

    override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome =
        dispatchInternal(node, variables) { true }

    override fun dispatch(
        node: AutomationNode,
        variables: Map<String, String>,
        isApprovalCurrent: () -> Boolean
    ): WorkflowActionOutcome = dispatchInternal(node, variables, isApprovalCurrent)

    private fun dispatchInternal(
        node: AutomationNode,
        variables: Map<String, String>,
        isApprovalCurrent: () -> Boolean
    ): WorkflowActionOutcome {
        if (!isApprovalCurrent()) {
            return WorkflowActionOutcome(false, "Workflow approval was revoked before the Android action.")
        }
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
            AutomationBlockType.OPEN_APP -> openApp(node, variables)
            AutomationBlockType.OPEN_URL -> openUrl(node)
            AutomationBlockType.DIAL_NUMBER -> dialNumber(node)
            AutomationBlockType.SHARE_TEXT -> shareText(node)
            AutomationBlockType.SET_VOLUME -> setVolume(node)
            AutomationBlockType.VIBRATE -> vibrate(node)
            AutomationBlockType.SET_SCREEN_BRIGHTNESS -> setScreenBrightness(node)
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
            AutomationBlockType.UI_TAP_NODE,
            AutomationBlockType.UI_SET_TEXT,
            AutomationBlockType.UI_SET_CHECKED,
            AutomationBlockType.UI_SCROLL,
            AutomationBlockType.UI_GLOBAL_ACTION -> uiActions.dispatch(node, variables, isApprovalCurrent)
            else -> accessibility.dispatch(node)
        }
    }

    private fun openApp(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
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
        val categoriesExpression = node.config["categoriesExpression"].orEmpty()
        if (categoriesExpression.isNotBlank()) {
            val values = runCatching { AutomateExpressionEvaluator.evaluate(categoriesExpression, variables) }.getOrElse {
                return WorkflowActionOutcome(false, "ActivityStart Category expression failed: ${it.message}")
            } as? List<*> ?: return WorkflowActionOutcome(false, "ActivityStart Category expression must evaluate to an array.")
            values.forEachIndexed { index, value ->
                val category = value as? String
                    ?: return WorkflowActionOutcome(false, "ActivityStart category at index $index is not text.")
                intent.addCategory(category)
            }
        } else {
            val categories = node.config["categoriesJson"].orEmpty()
            if (categories.isNotBlank()) {
                val values = JSONArray(categories)
                for (index in 0 until values.length()) {
                    val category = values.optString(index).takeIf { it.isNotBlank() }
                        ?: return WorkflowActionOutcome(false, "Intent category at index $index is invalid.")
                    intent.addCategory(category)
                }
            }
        }
        val extrasExpression = node.config["extrasExpression"].orEmpty()
        if (extrasExpression.isNotBlank()) {
            val values = runCatching { AutomateExpressionEvaluator.evaluate(extrasExpression, variables) }.getOrElse {
                return WorkflowActionOutcome(false, "ActivityStart Extras expression failed: ${it.message}")
            } as? Map<*, *> ?: return WorkflowActionOutcome(false, "ActivityStart Extras expression must evaluate to a dictionary.")
            val bundle = runCatching { expressionMapToBundle(values) }.getOrElse {
                return WorkflowActionOutcome(false, "ActivityStart Extras contains an unsupported value: ${it.message}")
            }
            intent.putExtras(bundle)
        } else {
            val extras = node.config["extrasJson"].orEmpty()
            if (extras.isNotBlank()) {
                val bundle = runCatching { jsonExtrasToBundle(JSONObject(extras)) }.getOrElse {
                    return WorkflowActionOutcome(false, "Intent extras are invalid or unsupported: ${it.message}")
                }
                intent.putExtras(bundle)
            }
        }
        val importedFlags = node.config["intentFlags"]?.let { raw ->
            raw.toLongOrNull() ?: raw.removePrefix("0x").removePrefix("0X").toLongOrNull(16)
        }
        val expressionFlags = node.config["flagsExpression"].orEmpty()
        val resolvedFlags = if (expressionFlags.isNotBlank()) {
            runCatching { (AutomateExpressionEvaluator.evaluate(expressionFlags, variables) as? Number)?.toLong() }
                .getOrElse { return WorkflowActionOutcome(false, "ActivityStart Flags expression failed: ${it.message}") }
                ?: return WorkflowActionOutcome(false, "ActivityStart Flags expression must evaluate to a number.")
        } else importedFlags
        if (resolvedFlags != null) {
            if (resolvedFlags !in 0L..0xFFFFFFFFL) return WorkflowActionOutcome(false, "Intent flags are outside the supported 32-bit range.")
            intent.addFlags(resolvedFlags.toInt())
        }
        var launchOptions: Bundle? = null
        val optionsExpression = node.config["activityOptionsExpression"].orEmpty()
        if (optionsExpression.isNotBlank()) {
            val options = runCatching { AutomateExpressionEvaluator.evaluate(optionsExpression, variables) }.getOrElse {
                return WorkflowActionOutcome(false, "ActivityStart Launch options expression failed: ${it.message}")
            } as? Map<*, *> ?: return WorkflowActionOutcome(false, "ActivityStart Launch options must evaluate to a dictionary.")
            launchOptions = runCatching { expressionMapToBundle(options) }.getOrElse {
                return WorkflowActionOutcome(false, "ActivityStart Launch options are unsupported: ${it.message}")
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val chooserExpression = node.config["chooserExpression"].orEmpty()
        val launchIntent = if (chooserExpression.isNotBlank() &&
            runCatching { AutomateExpressionEvaluator.truthy(AutomateExpressionEvaluator.evaluate(chooserExpression, variables)) }.getOrDefault(false)
        ) Intent.createChooser(intent, node.config["chooserTitle"] ?: "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent
        return try {
            if (launchOptions != null && Build.VERSION.SDK_INT >= 16) app.startActivity(launchIntent, launchOptions)
            else app.startActivity(launchIntent)
            WorkflowActionOutcome(true, "Started Android intent for ${packageName.ifBlank { action }}.")
        } catch (error: Exception) {
            WorkflowActionOutcome(false, "Could not start Android intent: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun openUrl(node: AutomationNode): WorkflowActionOutcome {
        val uri = runCatching { Uri.parse(node.config["url"].orEmpty()) }.getOrNull()
            ?: return WorkflowActionOutcome(false, "OPEN_URL requires a valid URL.")
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) {
            return WorkflowActionOutcome(false, "Only valid HTTP and HTTPS URLs can be opened.")
        }
        return startIntent(Intent(Intent.ACTION_VIEW, uri), "Opened web address.")
    }

    private fun dialNumber(node: AutomationNode): WorkflowActionOutcome {
        val number = node.config["phoneNumber"].orEmpty().trim()
        if (number.isBlank()) return WorkflowActionOutcome(false, "DIAL_NUMBER requires phoneNumber.")
        return startIntent(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), "Opened the phone dialer.")
    }

    private fun shareText(node: AutomationNode): WorkflowActionOutcome {
        val text = node.config["text"].orEmpty()
        if (text.isBlank()) return WorkflowActionOutcome(false, "SHARE_TEXT requires text.")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            node.config["subject"]?.takeIf { it.isNotBlank() }?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(Intent.createChooser(send, node.config["chooserTitle"] ?: "Share with"), "Opened Android share sheet.")
    }

    private fun startIntent(intent: Intent, success: String): WorkflowActionOutcome = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        WorkflowActionOutcome(true, success)
    } catch (error: Exception) {
        WorkflowActionOutcome(false, "Android could not start the requested activity: ${error.message ?: error.javaClass.simpleName}")
    }

    private fun setVolume(node: AutomationNode): WorkflowActionOutcome {
        val percent = node.config["volumePercent"]?.toIntOrNull()
            ?: return WorkflowActionOutcome(false, "SET_VOLUME requires volumePercent (0–100).")
        if (percent !in 0..100) return WorkflowActionOutcome(false, "volumePercent must be between 0 and 100.")
        val stream = when (node.config["stream"]?.uppercase()) {
            "RING" -> AudioManager.STREAM_RING
            "ALARM" -> AudioManager.STREAM_ALARM
            "NOTIFICATION" -> AudioManager.STREAM_NOTIFICATION
            "SYSTEM" -> AudioManager.STREAM_SYSTEM
            else -> AudioManager.STREAM_MUSIC
        }
        val manager = app.getSystemService(AudioManager::class.java)
            ?: return WorkflowActionOutcome(false, "AudioManager is unavailable.")
        return runCatching {
            val target = (manager.getStreamMaxVolume(stream) * percent / 100.0).toInt()
            manager.setStreamVolume(stream, target, 0)
            WorkflowActionOutcome(true, "Set selected audio stream to $percent%.")
        }.getOrElse { WorkflowActionOutcome(false, "Could not set volume: ${it.message}") }
    }

    private fun vibrate(node: AutomationNode): WorkflowActionOutcome {
        val duration = (node.config["durationMs"]?.toLongOrNull() ?: 250L).coerceIn(1L, 5_000L)
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Vibrator::class.java)
        } ?: return WorkflowActionOutcome(false, "Device vibrator is unavailable.")
        return runCatching {
            vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            WorkflowActionOutcome(true, "Vibration requested for $duration ms.")
        }.getOrElse { WorkflowActionOutcome(false, "Vibration failed: ${it.message}") }
    }

    private fun setScreenBrightness(node: AutomationNode): WorkflowActionOutcome {
        val value = node.config["brightness"]?.toIntOrNull()
            ?: return WorkflowActionOutcome(false, "SET_SCREEN_BRIGHTNESS requires brightness (0–255).")
        if (value !in 0..255) return WorkflowActionOutcome(false, "brightness must be between 0 and 255.")
        if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(app)) {
            return try {
                app.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                WorkflowActionOutcome(false, "Android opened the special Write Settings permission screen; grant it there and retry.")
            } catch (error: Exception) {
                WorkflowActionOutcome(false, "Could not open Write Settings permission screen: ${error.message}")
            }
        }
        return if (Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)) {
            WorkflowActionOutcome(true, "Screen brightness set to $value/255.")
        } else WorkflowActionOutcome(false, "Android rejected the screen brightness setting.")
    }

    private fun expressionMapToBundle(values: Map<*, *>): Bundle {
        val bundle = Bundle()
        values.forEach { (rawKey, value) ->
            val key = rawKey as? String ?: throw IllegalArgumentException("Bundle keys must be text.")
            if (value is AutomateTypedValue) {
                putConvertedBundleValue(bundle, key, value.value, value.conversionType)
                return@forEach
            }
            when (value) {
                null -> bundle.putString(key, null)
                is String -> when (key) {
                    Intent.EXTRA_TEXT, Intent.EXTRA_TITLE, Intent.EXTRA_SUBJECT -> bundle.putCharSequence(key, value)
                    else -> bundle.putString(key, value)
                }
                is Boolean -> bundle.putBoolean(key, value)
                is Int -> bundle.putInt(key, value)
                is Long -> bundle.putLong(key, value)
                is Double -> bundle.putDouble(key, value)
                is Float -> bundle.putFloat(key, value)
                is Number -> bundle.putDouble(key, value.toDouble())
                is Map<*, *> -> bundle.putBundle(key, expressionMapToBundle(value))
                is List<*> -> when {
                    value.all { it is String } -> bundle.putStringArrayList(key, ArrayList(value.map { it as String }))
                    value.all { it is Boolean } -> bundle.putBooleanArray(key, BooleanArray(value.size) { value[it] as Boolean })
                    value.all { it is Number } -> bundle.putDoubleArray(key, DoubleArray(value.size) { (value[it] as Number).toDouble() })
                    else -> throw IllegalArgumentException("Mixed or nested arrays for '$key' need an explicit conversion type.")
                }
                else -> throw IllegalArgumentException("Unsupported value type for '$key'.")
            }
        }
        return bundle
    }

    private fun putConvertedBundleValue(bundle: Bundle, key: String, value: Any?, conversionType: String) {
        when (conversionType.uppercase()) {
            "STRING", "CHARSEQUENCE" -> bundle.putCharSequence(key, value?.toString())
            "BOOLEAN" -> bundle.putBoolean(key, AutomateExpressionEvaluator.truthy(value))
            "BYTE" -> bundle.putByte(key, (value as? Number)?.toByte() ?: value.toString().toByte())
            "SHORT" -> bundle.putShort(key, (value as? Number)?.toShort() ?: value.toString().toShort())
            "CHAR" -> bundle.putChar(key, value?.toString()?.firstOrNull() ?: '\u0000')
            "INT" -> bundle.putInt(key, (value as? Number)?.toInt() ?: value.toString().toInt())
            "LONG" -> bundle.putLong(key, (value as? Number)?.toLong() ?: value.toString().toLong())
            "FLOAT" -> bundle.putFloat(key, (value as? Number)?.toFloat() ?: value.toString().toFloat())
            "DOUBLE" -> bundle.putDouble(key, (value as? Number)?.toDouble() ?: value.toString().toDouble())
            "URI" -> bundle.putParcelable(key, Uri.parse(value?.toString().orEmpty()))
            "COMPONENTNAME" -> bundle.putParcelable(key,
                ComponentName.unflattenFromString(value?.toString().orEmpty())
                    ?: throw IllegalArgumentException("Invalid ComponentName value for '$key'."))
            "RECT" -> {
                val parts = value as? List<*> ?: throw IllegalArgumentException("Rect '$key' requires four integer values.")
                require(parts.size == 4 && parts.all { it is Number }) { "Rect '$key' requires four integer values." }
                bundle.putParcelable(key, Rect(
                    (parts[0] as Number).toInt(), (parts[1] as Number).toInt(),
                    (parts[2] as Number).toInt(), (parts[3] as Number).toInt()
                ))
            }
            "INTARRAY" -> bundle.putIntArray(key, (value as? List<*>)?.map { (it as Number).toInt() }?.toIntArray()
                ?: throw IllegalArgumentException("IntArray '$key' requires an array."))
            "LONGARRAY" -> bundle.putLongArray(key, (value as? List<*>)?.map { (it as Number).toLong() }?.toLongArray()
                ?: throw IllegalArgumentException("LongArray '$key' requires an array."))
            "FLOATARRAY" -> bundle.putFloatArray(key, (value as? List<*>)?.map { (it as Number).toFloat() }?.toFloatArray()
                ?: throw IllegalArgumentException("FloatArray '$key' requires an array."))
            "DOUBLEARRAY" -> bundle.putDoubleArray(key, (value as? List<*>)?.map { (it as Number).toDouble() }?.toDoubleArray()
                ?: throw IllegalArgumentException("DoubleArray '$key' requires an array."))
            "BOOLEANARRAY" -> bundle.putBooleanArray(key, (value as? List<*>)?.map { AutomateExpressionEvaluator.truthy(it) }?.toBooleanArray()
                ?: throw IllegalArgumentException("BooleanArray '$key' requires an array."))
            "STRINGARRAY", "STRINGLIST", "CHARSEQUENCELIST" -> bundle.putStringArrayList(key,
                ArrayList((value as? List<*>)?.map { it?.toString().orEmpty() }
                    ?: throw IllegalArgumentException("String list '$key' requires an array.")))
            "BUNDLE" -> bundle.putBundle(key, expressionMapToBundle(value as? Map<*, *>
                ?: throw IllegalArgumentException("Bundle '$key' requires a dictionary.")))
            else -> throw IllegalArgumentException("Automate conversion type '$conversionType' is not implemented.")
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
