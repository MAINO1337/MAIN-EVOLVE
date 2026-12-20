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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Collects foreground/background package transitions only after the user grants
 * Android's special Usage Access permission. It never reads screen text or view content.
 */
class UsageStatsObserver(
    context: Context,
    private val repository: EventRepository,
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS
) {
    private val appContext = context.applicationContext
    private val usageStatsManager = appContext.getSystemService(UsageStatsManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var lastPollTime = 0L

    fun start() {
        if (pollJob?.isActive == true) return
        if (!hasUsageAccess(appContext)) {
            scope.launch {
                repository.record(
                    "USAGE_ACCESS_REQUIRED",
                    "UsageStatsManager",
                    "App-usage observation is disabled until the user enables Usage Access in Android settings."
                )
            }
            return
        }
        lastPollTime = (System.currentTimeMillis() - pollIntervalMillis).coerceAtLeast(0L)
        pollJob = scope.launch {
            while (isActive) {
                poll()
                delay(pollIntervalMillis)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun poll() {
        if (!hasUsageAccess(appContext)) {
            stop()
            return
        }
        val now = System.currentTimeMillis()
        if (now <= lastPollTime) return
        val events = runCatching { usageStatsManager.queryEvents(lastPollTime, now) }.getOrNull()
        lastPollTime = now
        if (events == null) return

        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED,
                UsageEvents.Event.MOVE_TO_FOREGROUND -> "APP_FOREGROUND"
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.MOVE_TO_BACKGROUND -> "APP_BACKGROUND"
                else -> null
            } ?: continue
            val packageName = event.packageName?.takeIf {
                it.isNotBlank() && it != appContext.packageName && it.length <= 255
            } ?: continue
            repository.record(
                type = type,
                source = SOURCE,
                summary = if (type == "APP_FOREGROUND") "An app entered the foreground." else "An app left the foreground.",
                attributes = "package=$packageName",
                timestamp = event.timeStamp
            )
        }
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MILLIS = 10_000L
        const val SOURCE = "UsageStatsManager"

        fun hasUsageAccess(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            return appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }
    }
}
