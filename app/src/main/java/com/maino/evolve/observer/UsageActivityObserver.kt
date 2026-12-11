package com.maino.evolve.observer

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineStart\nimport kotlinx.coroutines.currentCoroutineContext\nimport kotlinx.coroutines.job\nimport kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Optional app-context observer gated by Android Usage Access and a separate in-app toggle. */
class UsageActivityObserver(context: Context, private val repository: EventRepository) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(UsageStatsManager::class.java)
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    @Synchronized
    fun start() {
        if (pollingJob?.isActive == true) return
        if (!hasUsageAccess(appContext)) {
            scope.launch {
                repository.record(
                    "APP_USAGE_PERMISSION_REQUIRED",
                    "UsageStatsManager",
                    "Optional app-context observation is waiting for Usage Access."
                )
            }
            return
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = currentCoroutineContext().job
            var cursor = preferences.getLong(LAST_READ_KEY, 0L)
            var consecutiveErrors = 0
            try {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (cursor <= 0L || cursor > now) {\n                        cursor = now\n                        preferences.edit().putLong(LAST_READ_KEY, cursor).apply()\n                    }
                    if (now > cursor) {
                        try {
                            val events = manager.queryEvents(cursor, now)
                            val event = UsageEvents.Event()
                            while (events.hasNextEvent()) {
                                events.getNextEvent(event)
                                val mapped = UsageActivityEventMapper.map(
                                    event.packageName, event.eventType, event.timeStamp, appContext.packageName
                                ) ?: continue
                                if (mapped.timestamp > cursor && mapped.timestamp <= now) repository.record(mapped)
                            }
                            cursor = now
                            preferences.edit().putLong(LAST_READ_KEY, cursor).apply()
                            consecutiveErrors = 0
                        } catch (_: SecurityException) {
                            repository.record(
                                "APP_USAGE_PERMISSION_REVOKED",
                                "UsageStatsManager",
                                "Usage Access was revoked; app-context observation stopped."
                            )
                            cursor = System.currentTimeMillis()
                            preferences.edit().putLong(LAST_READ_KEY, cursor).apply()
                            break
                        } catch (error: RuntimeException) {
                            consecutiveErrors++
                            if (consecutiveErrors == 1) repository.record(
                                "APP_USAGE_OBSERVER_ERROR",
                                "UsageStatsManager",
                                "App-context observation error: " + error.javaClass.simpleName
                            )
                            if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) break
                        }
                    }
                    delay(POLL_INTERVAL_MILLIS)
                }
            } finally {
                synchronized(this@UsageActivityObserver) { if (pollingJob === currentJob) pollingJob = null }
            }
        }
        pollingJob = job
        job.start()
    }

    @Synchronized
    fun stop() {
        pollingJob?.cancel()
        pollingJob = null
        // Do not backfill app usage from periods when the user had observation off.
        preferences.edit().putLong(LAST_READ_KEY, System.currentTimeMillis()).apply()
    }

    fun close() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val PREFERENCES = "evolve_settings"
        private const val LAST_READ_KEY = "usage_events_last_read"
        private const val POLL_INTERVAL_MILLIS = 30_000L
        private const val MAX_CONSECUTIVE_ERRORS = 3

        fun hasUsageAccess(context: Context): Boolean = runCatching {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}
