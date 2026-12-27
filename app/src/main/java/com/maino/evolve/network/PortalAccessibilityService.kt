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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import com.maino.evolve.observer.DeviceObservationService
import java.util.Locale

/**
 * Observes allowlisted captive-portal/browser packages. The notification action itself is
 * the explicit per-step user approval. Terms, privacy checkboxes and credential fields are
 * never changed or submitted automatically.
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
    private var lastApprovedPackage: String? = null
    private var lastApprovedAt = 0L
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

        // Keep the candidate alive while the user opens the notification shade or our
        // app's notification action is dispatched. Neither action changes the portal tree.
        if (packageName == applicationContext.packageName || packageName == SYSTEM_UI_PACKAGE) return
        if (packageName !in allowedPackages) {
            clearPending()
            lastApprovedPackage = null
            lastApprovedAt = 0L
            return
        }

        val root = try { rootInActiveWindow } catch (_: RuntimeException) { null } ?: return
        val found = findAction(root, 0, intArrayOf(0))
        if (found == null) {
            clearPending()
            return
        }

        val label = found.second.take(80)
        val now = SystemClock.elapsedRealtime()
        if (pendingNode != null && pendingPackage == packageName &&
            pendingLabel == label && now - capturedAt <= ACTION_MAX_AGE_MS
        ) {
            found.first.recycle()
            return
        }

        clearPending()
        pendingNode = found.first
        pendingPackage = packageName
        pendingLabel = label
        capturedAt = now
        promptForApproval()
    }

    private fun findAction(
        node: AccessibilityNodeInfo,
        depth: Int,
        visited: IntArray
    ): Pair<AccessibilityNodeInfo, String>? {
        if (depth > MAX_DEPTH || visited[0]++ >= MAX_NODES || !node.isVisibleToUser) return null
        val className = node.className?.toString().orEmpty()
        // Never inspect editable/password node text; portal credentials remain private.
        if (node.isPassword || node.isEditable || className.contains("EditText", true)) return null
        val label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim()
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
        val approvalIntent = Intent(this, PortalStepApprovalReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this, APPROVAL_REQUEST_CODE, approvalIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notificationManager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Wi-Fi sign-in needs your approval")
                .setContentText("Activate “$pendingLabel” once. Terms and credentials are never changed automatically.")
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .addAction(android.R.drawable.ic_menu_view, "Approve once", pendingIntent)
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
        lastApprovedPackage = null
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
        if (activated) {
            lastActivationAt = now
            lastApprovedPackage = packageName
            lastApprovedAt = now
            DeviceObservationService.requestImmediateWifiProbe()
        }
        clearPending()
        return activated
    }

    private fun dismissApprovedPortal() {
        val approvedPackage = lastApprovedPackage ?: return
        val now = SystemClock.elapsedRealtime()
        if (approvedPackage !in allowedPackages || now - lastApprovedAt > DISMISS_WINDOW_MS) {
            lastApprovedPackage = null
            lastApprovedAt = 0L
            return
        }
        if (performGlobalAction(GLOBAL_ACTION_BACK)) {
            lastApprovedPackage = null
            lastApprovedAt = 0L
        }
    }

    companion object {
        private const val CHANNEL_ID = "maino_evolve_portal_approval"
        private const val NOTIFICATION_ID = 7310
        private const val APPROVAL_REQUEST_CODE = 7311
        private const val MAX_DEPTH = 12
        private const val MAX_NODES = 400
        private const val PROMPT_COOLDOWN_MS = 1_500L
        private const val ACTION_MAX_AGE_MS = 30_000L
        private const val DISMISS_WINDOW_MS = 60_000L
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        @Volatile private var activeInstance: PortalAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val configured = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val target = ComponentName(context, PortalAccessibilityService::class.java)
            return configured.split(':').any { ComponentName.unflattenFromString(it.trim()) == target }
        }

        fun approvePendingAction(): Boolean = activeInstance?.activatePendingAction() ?: false

        /** Close only the portal page for which the user explicitly approved a step. */
        fun dismissPortalIfValidated() {
            val service = activeInstance ?: return
            Handler(Looper.getMainLooper()).post {
                if (activeInstance === service) service.dismissApprovedPortal()
            }
        }
    }
}
