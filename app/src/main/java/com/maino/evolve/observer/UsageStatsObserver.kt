package com.maino.evolve.observer

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Optional package-level app foreground observation. It runs only while the
 * user-enabled observation foreground service is active and Usage Access is
 * explicitly granted in Android Settings. No screen contents, UI text,
 * notifications, keystrokes, accessibility tree or messages are collected.
 */
class UsageStatsObserver(context: Context, private val repository: EventRepository) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(UsageStatsManager::class.java)
    private val tracker = ForegroundAppTransitionTracker(appContext.packageName)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    fun start() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            var cursor = (System.currentTimeMillis() - INITIAL_LOOKBACK_MILLIS).coerceAtLeast(1L)
            var accessWasGranted = false
            var permissionNoticeRecorded = false
            while (isActive) {
                val now = System.currentTimeMillis()
                if (hasUsageAccess(appContext)) {
                    if (!accessWasGranted) {
                        cursor = (now - INITIAL_LOOKBACK_MILLIS).coerceAtLeast(1L)
                        repository.record("APP_USAGE_ACCESS_GRANTED", "UsageStatsManager",
                            "Optional package-level app-usage learning is active.")
                    }
                    accessWasGranted = true
                    try {
                        collect(cursor, now)
                    } catch (error: SecurityException) {
                        accessWasGranted = false
                        tracker.reset()
                        repository.record("APP_USAGE_ACCESS_REVOKED", "UsageStatsManager",
                            "Usage Access became unavailable; app-usage observation paused.")
                    } catch (error: RuntimeException) {
                        repository.record("APP_USAGE_OBSERVER_ERROR", "UsageStatsManager",
                            "App-usage polling failed: " + error.javaClass.simpleName)
                    }
                } else {
                    if (accessWasGranted) {
                        repository.record("APP_USAGE_ACCESS_REVOKED", "UsageStatsManager",
                            "Usage Access was revoked; app-usage observation paused.")
                        tracker.reset()
                    }
                    accessWasGranted = false
                    cursor = now
                    if (!permissionNoticeRecorded) {
                        repository.record("APP_USAGE_ACCESS_REQUIRED", "UsageStatsManager",
                            "App-usage learning is waiting for optional Usage Access approval in Android Settings.")
                        permissionNoticeRecorded = true
                    }
                }
                cursor = now
                delay(POLL_INTERVAL_MILLIS)
            }
            pollingJob = null
        }
    }

    private suspend fun collect(begin: Long, end: Long) {
        if (end <= begin) return
        val usageEvents = manager.queryEvents(begin, end) ?: return
        val event = UsageEvents.Event()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val packageName = event.packageName.orEmpty()
            val transitions = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> tracker.onForeground(packageName)
                UsageEvents.Event.ACTIVITY_PAUSED -> tracker.onBackground(packageName)
                else -> emptyList()
            }
            transitions.forEach { transition ->
                repository.recordAt(
                    type = transition.type,
                    source = "UsageStatsManager",
                    summary = transition.type + ": " + transition.packageName,
                    attributes = "packageName=" + transition.packageName,
                    timestamp = event.timeStamp
                )
            }
        }
    }

    fun close() {
        pollingJob?.cancel()
        pollingJob = null
        scope.cancel()
    }

    companion object {
        private const val POLL_INTERVAL_MILLIS = 15_000L
        private const val INITIAL_LOOKBACK_MILLIS = 30_000L

        fun hasUsageAccess(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            return appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }
    }
}
