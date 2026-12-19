package com.maino.evolve.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.engine.AutomateThisUiCapturePolicy
import com.maino.evolve.engine.UiCaptureMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private lateinit var eventRepository: EventRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        gestureDispatcher = AndroidGestureDispatcher()
        uiNodeDriver = AndroidUiNodeDriver(applicationContext, gestureDispatcher)
        eventRepository = EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao())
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
        if (event == null) return
        // Invalidate the value snapshot only; event text and node content are never retained.
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_SELECTED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> uiNodeDriver.invalidate(this)
            else -> Unit
        }
        recordExplicitTaskCaptureEvent(event)
    }

    /**
     * Interaction metadata is recorded only while the user has enabled Automate This.
     * Text, content descriptions, typed values and notification events are never read.
     */
    private fun recordExplicitTaskCaptureEvent(event: AccessibilityEvent) {
        if (!getSharedPreferences("evolve_settings", MODE_PRIVATE)
                .getBoolean("task_capture_enabled", false)
        ) return

        val eventType = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "UI_NODE_CLICKED"
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> "UI_NODE_FOCUSED"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "UI_NODE_SCROLLED"
            AccessibilityEvent.TYPE_VIEW_SELECTED -> "UI_NODE_SELECTED"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "UI_WINDOW_CHANGED"
            else -> return
        }
        val packageName = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val defaultImePackage = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        )?.substringBefore('/')
        if (AutomateThisUiCapturePolicy.shouldIgnorePackage(packageName, this.packageName, defaultImePackage)) return

        var viewId: String? = null
        var className: String? = event.className?.toString()
        var clickable: Boolean? = null
        var checkable: Boolean? = null
        var editable: Boolean? = null
        var scrollable: Boolean? = null
        var enabled: Boolean? = null
        val source = event.source
        if (source != null) {
            try {
                val sensitive = AutomateThisUiCapturePolicy.isSensitiveNode(
                    password = source.isPassword,
                    accessibilityDataSensitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        source.isAccessibilityDataSensitive,
                    viewId = source.viewIdResourceName
                )
                if (sensitive) return
                viewId = source.viewIdResourceName
                className = source.className?.toString() ?: className
                clickable = source.isClickable
                checkable = source.isCheckable
                editable = source.isEditable
                scrollable = source.isScrollable
                enabled = source.isEnabled
            } finally {
                source.recycle()
            }
        } else if (eventType != "UI_WINDOW_CHANGED") {
            return
        }

        if (eventType != "UI_WINDOW_CHANGED" && viewId.isNullOrBlank() && className.isNullOrBlank()) return
        val scrollDirection = if (eventType == "UI_NODE_SCROLLED") {
            val dx = event.scrollDeltaX
            val dy = event.scrollDeltaY
            if (dx == 0 && dy == 0) null
            else if (kotlin.math.abs(dy) >= kotlin.math.abs(dx)) {
                if (dy > 0) "DOWN" else "UP"
            } else {
                if (dx > 0) "RIGHT" else "LEFT"
            }
        } else null
        val metadata = UiCaptureMetadata(
            eventType = eventType,
            packageName = packageName,
            viewId = viewId,
            className = className,
            clickable = clickable,
            checkable = checkable,
            editable = editable,
            scrollable = scrollable,
            enabled = enabled,
            scrollDirection = scrollDirection
        )
        val nowUptime = SystemClock.uptimeMillis()
        val timestamp = if (event.eventTime > 0L) {
            System.currentTimeMillis() - (nowUptime - event.eventTime).coerceAtLeast(0L)
        } else {
            System.currentTimeMillis()
        }
        val attributes = AutomateThisUiCapturePolicy.attributes(metadata)
        val summary = AutomateThisUiCapturePolicy.summary(metadata)
        serviceScope.launch {
            runCatching {
                eventRepository.recordAt(
                    type = eventType,
                    source = "AutomateThisAccessibility",
                    summary = summary,
                    attributes = attributes,
                    timestamp = timestamp
                )
            }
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
        serviceScope.cancel()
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
