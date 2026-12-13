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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Optional app-context observer. It records package-level foreground transitions only;
 * it cannot read screen content, messages, passwords, or text typed inside other apps.
 */
class AppUsageObserver(
    context: Context,
    private val repository: EventRepository,
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var lastQueryTime = System.currentTimeMillis() - pollIntervalMillis
    private var lastEventTimestamp = lastQueryTime
    private val usageManager = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    fun hasUsageAccess(): Boolean = hasUsageAccess(appContext)

    fun start() {
        if (pollingJob?.isActive == true) return
        if (!hasUsageAccess() || usageManager == null) {
            scope.launch {
                repository.record(
                    "APP_USAGE_PERMISSION_REQUIRED",
                    "AppUsageObserver",
                    "App awareness is waiting for Android Usage Access permission."
                )
            }
            return
        }
        pollingJob = scope.launch {
            repository.record("APP_USAGE_OBSERVER_STARTED", "AppUsageObserver", "Package-level app awareness started.")
            while (isActive) {
                poll()
                delay(pollIntervalMillis)
            }
        }
    }

    fun stop() {
        pollingJob?.cancel()
        pollingJob = null
        scope.cancel()
    }

    private suspend fun poll() {
        val manager = usageManager ?: return
        val now = System.currentTimeMillis()
        val start = lastQueryTime.coerceAtMost(now)
        lastQueryTime = now
        val events = runCatching { manager.queryEvents(start, now) }.getOrNull() ?: return
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(event)) break
            if (event.timeStamp <= lastEventTimestamp) continue
            lastEventTimestamp = event.timeStamp
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED &&
                event.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND
            ) continue
            val packageName = event.packageName?.takeIf {
                it.isNotBlank() && it != appContext.packageName
            } ?: continue
            repository.record(
                type = "APP_FOREGROUND",
                source = "AppUsageObserver",
                summary = "An app moved to the foreground.",
                attributes = "packageName=$packageName;eventTime=${event.timeStamp}"
            )
        }
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MILLIS = 30_000L

        fun hasUsageAccess(context: Context): Boolean {
            val app = context.applicationContext
            val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            return runCatching {
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    app.packageName
                ) == AppOpsManager.MODE_ALLOWED
            }.getOrDefault(false)
        }
    }
}
