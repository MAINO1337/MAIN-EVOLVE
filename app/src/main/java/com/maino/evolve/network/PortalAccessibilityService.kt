package com.maino.evolve.network

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import java.util.Locale

/**
 * Observes only allowlisted captive-portal/browser packages. It never reads form values,
 * checks consent boxes or activates controls until the user approves that individual action.
 */
class PortalAccessibilityService : AccessibilityService() {
    private val allowedPackages = setOf(
        "com.android.captiveportallogin",
        "com.google.android.captiveportallogin",
        "com.android.chrome",
        "com.android.browser"
    )
    private val actionWords = listOf("connect", "login", "log in", "sign in", "continue", "next", "accept", "ok", "get online", "submit")
    private var pendingNode: AccessibilityNodeInfo? = null
    private var pendingPackage: String? = null
    private var pendingLabel = ""
    private var capturedAt = 0L
    private var lastActivationAt: Long? = null
    private var lastPromptAt = 0L
    private lateinit var notificationManager: NotificationManager

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        notificationManager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Wi-Fi portal approvals", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "One-step confirmation requests for supported Wi-Fi sign-in pages."
                    setShowBadge(false)
                }
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)) return
        val packageName = event.packageName?.toString() ?: return
        if (packageName !in allowedPackages) {
            clearPending()
            return
        }
        val root = try { rootInActiveWindow } catch (_: RuntimeException) { null } ?: return
        clearPending()
        val found = findAction(root, 0, intArrayOf(0))
        if (found != null) {
            pendingNode = found.first
            pendingPackage = packageName
            pendingLabel = found.second.take(80)
            capturedAt = SystemClock.elapsedRealtime()
            promptForApproval()
        }
    }

    private fun findAction(
        node: AccessibilityNodeInfo,
        depth: Int,
        visited: IntArray
    ): Pair<AccessibilityNodeInfo, String>? {
        if (depth > MAX_DEPTH || visited[0]++ >= MAX_NODES || !node.isVisibleToUser) return null
        val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
        val className = node.className?.toString().orEmpty()
        val normalized = label.lowercase(Locale.ROOT)
        val forbidden = className.contains("CheckBox", true) ||
            className.contains("Switch", true) ||
            listOf("terms", "conditions", "privacy", "agree", "password", "username").any(normalized::contains)
        if (!forbidden && label.isNotBlank() && actionWords.any(normalized::contains) &&
            (node.isClickable || className.contains("Button", true)) && node.isEnabled
        ) return AccessibilityNodeInfo.obtain(node) to label

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val result = findAction(child, depth + 1, visited)
            child.recycle()
            if (result != null) return result
        }
        return null
    }

    private fun promptForApproval() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPromptAt < PROMPT_COOLDOWN_MS) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!notificationManager.areNotificationsEnabled()) return
        lastPromptAt = now
        val approvalIntent = Intent(this, PortalStepApprovalActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, APPROVAL_REQUEST_CODE, approvalIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notificationManager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Wi-Fi sign-in needs your approval")
                .setContentText("Review one visible portal navigation button. No terms or credentials will be submitted.")
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .addAction(android.R.drawable.ic_menu_view, "Review action", pendingIntent)
                .build()
        )
    }

    private fun clearPending() {
        pendingNode?.recycle()
        pendingNode = null
        pendingPackage = null
        pendingLabel = ""
        if (::notificationManager.isInitialized) notificationManager.cancel(NOTIFICATION_ID)
    }

    override fun onInterrupt() = clearPending()

    override fun onDestroy() {
        clearPending()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    private fun activatePendingAction(): Boolean {
        val node = pendingNode ?: return false
        val packageName = pendingPackage ?: return false
        val now = SystemClock.elapsedRealtime()
        val label = pendingLabel.lowercase(Locale.ROOT)
        if (packageName !in allowedPackages || now - capturedAt > ACTION_MAX_AGE_MS ||
            !WifiRecoveryPolicy.mayActivateControl(lastActivationAt, now, PROMPT_COOLDOWN_MS) ||
            listOf("terms", "conditions", "privacy", "agree", "password", "username").any(label::contains)
        ) {
            clearPending()
            return false
        }
        val activated = try { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) } catch (_: RuntimeException) { false }
        if (activated) lastActivationAt = now
        clearPending()
        return activated
    }

    companion object {
        private const val CHANNEL_ID = "maino_evolve_portal_approval"
        private const val NOTIFICATION_ID = 7310
        private const val APPROVAL_REQUEST_CODE = 7311
        private const val MAX_DEPTH = 12
        private const val MAX_NODES = 400
        private const val PROMPT_COOLDOWN_MS = 1_500L
        private const val ACTION_MAX_AGE_MS = 30_000L
        @Volatile private var activeInstance: PortalAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val configured = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val target = ComponentName(context, PortalAccessibilityService::class.java)
            return configured.split(':').any { ComponentName.unflattenFromString(it.trim()) == target }
        }

        fun pendingActionLabel(): String = activeInstance?.pendingLabel.orEmpty()
        fun approvePendingAction(): Boolean = activeInstance?.activatePendingAction() ?: false
    }
}
