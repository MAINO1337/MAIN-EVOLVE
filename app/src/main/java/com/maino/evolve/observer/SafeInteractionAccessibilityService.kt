package com.maino.evolve.observer

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional, user-enabled interaction observer. It records only package + resource ID
 * for clicked controls. It never reads event text, node text, descriptions, or keystrokes.
 */
class SafeInteractionAccessibilityService : AccessibilityService() {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository: EventRepository by lazy {
        EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val accessibilityEvent = event ?: return
        if (accessibilityEvent.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        if (!getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(OBSERVATION_ENABLED, false)) return

        val packageName = accessibilityEvent.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (packageName == this.packageName || packageName == "com.android.systemui") return
        if (sensitivePackageHints.any { packageName.contains(it, ignoreCase = true) }) return

        val node = accessibilityEvent.source ?: return
        try {
            if (node.isPassword) return
            val className = node.className?.toString().orEmpty()
            if (className.contains("EditText", ignoreCase = true)) return

            val viewId = node.viewIdResourceName?.takeIf { id ->
                id.isNotBlank() && id.length <= MAX_VIEW_ID_LENGTH &&
                    sensitiveViewHints.none { id.contains(it, ignoreCase = true) }
            } ?: return
            val eventTimestamp = accessibilityEvent.eventTime

            ioScope.launch {
                repository.record(
                    type = "UI_CLICK",
                    source = SOURCE,
                    summary = "A non-sensitive UI control was activated.",
                    attributes = "package=$packageName;view_id=$viewId",
                    timestamp = eventTimestamp
                )
            }
        } finally {
            node.recycle()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        ioScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PREFERENCES = "evolve_settings"
        private const val OBSERVATION_ENABLED = "observation_enabled"
        private const val MAX_VIEW_ID_LENGTH = 120
        private const val SOURCE = "AccessibilityService"

        private val sensitiveViewHints = listOf(
            "password", "passwd", "pin", "cvv", "card", "otp",
            "secret", "token", "credential", "auth"
        )
        private val sensitivePackageHints = listOf(
            "bank", "wallet", "payment", "paypal", "password", "authenticator"
        )

        fun isEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabledServices.split(':').any { flattened ->
                val component = ComponentName.unflattenFromString(flattened)
                component != null &&
                    component.packageName == context.packageName &&
                    component.className == SafeInteractionAccessibilityService::class.java.name
            }
        }
    }
}
