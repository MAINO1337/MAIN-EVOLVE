package com.maino.evolve.observer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.maino.evolve.automate.AutomateThisStore

/**
 * Captures structural UI metadata only when the user has started a demonstration
 * or explicitly enabled passive recurrence learning.
 */
class AutomateThisAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!AutomateThisStore.isSessionActive(this) &&
            !AutomateThisStore.isPassiveLearningEnabled(this)) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val source = event.source
        try {
            if (source?.isPassword == true) return
            val className = source?.className?.toString().orEmpty()
            if (className.contains("EditText", ignoreCase = true)) return
            AutomateThisStore.record(
                context = this,
                packageName = event.packageName?.toString().orEmpty(),
                eventType = if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) "CLICK" else "SCREEN",
                className = className,
                viewId = source?.viewIdResourceName.orEmpty()
            )
        } finally {
            source?.recycle()
        }
    }

    override fun onInterrupt() = Unit
}
