package com.maino.evolve.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import com.nexflow.core.automation.ui.UiNodeDriver
import com.nexflow.uiautomation.AndroidGestureDispatcher
import com.nexflow.uiautomation.AndroidUiNodeDriver

/**
 * Optional, explicitly user-enabled bridge for UI automation.
 *
 * The service reads the foreground app's accessibility tree only on demand,
 * when an explicitly approved UI action asks for a fresh snapshot. It excludes
 * password and accessibility-sensitive nodes, stores no screen text, captures
 * no keystrokes, and does not observe notifications.
 */
class EvolveAccessibilityService : AccessibilityService() {
    private lateinit var gestureDispatcher: AndroidGestureDispatcher
    private lateinit var uiNodeDriver: AndroidUiNodeDriver

    override fun onCreate() {
        super.onCreate()
        gestureDispatcher = AndroidGestureDispatcher()
        uiNodeDriver = AndroidUiNodeDriver(applicationContext, gestureDispatcher)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            flags = flags or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        gestureDispatcher.connected(this)
        uiNodeDriver.connected(this)
        activeService = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Invalidate the value snapshot only; event text and node content are never retained.
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> uiNodeDriver.invalidate(this)
            else -> Unit
        }
    }

    fun uiDriver(): UiNodeDriver? = if (::uiNodeDriver.isInitialized) uiNodeDriver else null

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (::uiNodeDriver.isInitialized) uiNodeDriver.disconnected(this)
        if (::gestureDispatcher.isInitialized) gestureDispatcher.disconnected(this)
        if (activeService === this) activeService = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (::uiNodeDriver.isInitialized) uiNodeDriver.disconnected(this)
        if (::gestureDispatcher.isInitialized) gestureDispatcher.disconnected(this)
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun tap(x: Float, y: Float, durationMillis: Long = 80L): Boolean {
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        if (!x.isFinite() || !y.isFinite() || x < 0f || y < 0f ||
            x >= width || y >= height || durationMillis !in 50L..1_000L
        ) return false

        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMillis))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile private var activeService: EvolveAccessibilityService? = null

        fun current(): EvolveAccessibilityService? = activeService
    }
}
