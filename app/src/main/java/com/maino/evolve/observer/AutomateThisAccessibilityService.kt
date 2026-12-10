package com.maino.evolve.observer

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.maino.evolve.automate.AutomateThisStore
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.EvolveDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Captures only structural UI metadata after explicit user enablement.
 * It never reads node text, descriptions, typed values, screenshots or clipboard data.
 */
class AutomateThisAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runtime: ApprovedAutomationRuntime by lazy {
        ApprovedAutomationRuntimeFactory.create(applicationContext)
    }
    private val eventRepository: EventRepository by lazy {
        EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao()) { event ->
            runtime.coordinator.dispatch(event)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!AutomateThisStore.isSessionActive(this) &&
            !AutomateThisStore.isPassiveLearningEnabled(this)) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val source = event.source
        try {
            val sanitized = AccessibilitySignalSanitizer.sanitize(
                packageName = event.packageName?.toString().orEmpty(),
                eventType = if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) "CLICK" else "SCREEN",
                className = source?.className?.toString().orEmpty(),
                viewId = source?.viewIdResourceName.orEmpty(),
                isPassword = source?.isPassword == true
            ) ?: return

            AutomateThisStore.record(
                context = this,
                packageName = sanitized.packageName,
                eventType = sanitized.eventType,
                className = sanitized.className,
                viewId = sanitized.viewId
            )

            val normalizedType = if (sanitized.eventType == "CLICK") "UI_CONTROL_CLICKED" else "APP_FOREGROUND"
            val attributes = "package=${sanitized.packageName};class=${sanitized.className};viewId=${sanitized.viewId}"
            serviceScope.launch {
                runCatching {
                    eventRepository.record(
                        type = normalizedType,
                        source = "AccessibilityStructure",
                        summary = "Structural UI event observed; no UI text or entered values collected.",
                        attributes = attributes
                    )
                }
            }
        } finally {
            source?.recycle()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope.launch {
            runtime.executionRepository.recoverInterrupted()
            runtime.executionRepository.prune()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
