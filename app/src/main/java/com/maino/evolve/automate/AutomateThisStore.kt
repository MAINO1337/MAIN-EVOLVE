package com.maino.evolve.automate

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

data class AutomateThisObservation(
    val timestamp: Long,
    val packageName: String,
    val eventType: String,
    val className: String,
    val viewId: String
)

data class AutomateThisSession(
    val startedAt: Long,
    val endedAt: Long,
    val observations: List<AutomateThisObservation>
)

object AutomateThisStore {
    private const val PREFS = "automate_this_observer"
    private const val ACTIVE = "session_active"
    private const val STARTED = "session_started_at"
    private const val EVENTS = "session_events"
    private const val HISTORY = "session_history"
    private const val PASSIVE_ENABLED = "passive_learning_enabled"
    private const val PASSIVE_EVENTS = "passive_events"
    private const val RETENTION_DAYS = "retention_days"
    private const val MAX_EVENTS = 500
    private const val MAX_PASSIVE_EVENTS = 1_000
    private const val MAX_SESSIONS = 20
    private const val DEFAULT_RETENTION_DAYS = 7

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, com.maino.evolve.observer.AutomateThisAccessibilityService::class.java)
            .flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun isSessionActive(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ACTIVE, false)

    fun isPassiveLearningEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PASSIVE_ENABLED, false)

    fun setPassiveLearningEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PASSIVE_ENABLED, enabled).apply()
        if (enabled) prunePassiveEvents(context)
    }

    fun retentionDays(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(RETENTION_DAYS, DEFAULT_RETENTION_DAYS).coerceIn(1, 30)

    fun setRetentionDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(RETENTION_DAYS, days.coerceIn(1, 30)).apply()
        prunePassiveEvents(context)
    }

    fun passiveObservationCount(context: Context): Int {
        prunePassiveEvents(context)
        val array = runCatching {
            JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PASSIVE_EVENTS, "[]"))
        }.getOrElse { JSONArray() }
        return array.length()
    }

    fun clearPassiveHistory(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PASSIVE_EVENTS, "[]")
            .putString(HISTORY, "[]")
            .apply()
    }

    fun startSession(context: Context): Long {
        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(ACTIVE, true)
            .putLong(STARTED, now)
            .putString(EVENTS, "[]")
            .apply()
        return now
    }

    fun record(context: Context, packageName: String, eventType: String, className: String, viewId: String) {
        if (packageName.isBlank() || packageName == context.packageName) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sessionActive = prefs.getBoolean(ACTIVE, false)
        val passiveEnabled = prefs.getBoolean(PASSIVE_ENABLED, false)
        if (!sessionActive && !passiveEnabled) return

        val key = if (sessionActive) EVENTS else PASSIVE_EVENTS
        val limit = if (sessionActive) MAX_EVENTS else MAX_PASSIVE_EVENTS
        val array = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrElse { JSONArray() }
        if (array.length() >= limit) {
            if (!sessionActive) {
                val trimmed = JSONArray()
                for (i in (array.length() - limit + 1).coerceAtLeast(0) until array.length()) {
                    trimmed.put(array.getJSONObject(i))
                }
                trimmed.put(observationJson(packageName, eventType, className, viewId))
                prefs.edit().putString(key, trimmed.toString()).apply()
            }
            return
        }
        array.put(observationJson(packageName, eventType, className, viewId))
        prefs.edit().putString(key, array.toString()).apply()
        if (!sessionActive) prunePassiveEvents(context)
    }

    fun finishSession(context: Context): AutomateThisSession {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val endedAt = System.currentTimeMillis()
        val startedAt = prefs.getLong(STARTED, endedAt)
        val observations = decode(prefs.getString(EVENTS, "[]"))
        prefs.edit().putBoolean(ACTIVE, false).apply()
        val history = runCatching { JSONArray(prefs.getString(HISTORY, "[]")) }.getOrElse { JSONArray() }
        val fingerprint = AutomateThisInference.fingerprint(observations)
        if (observations.isNotEmpty()) {
            history.put(JSONObject()
                .put("startedAt", startedAt)
                .put("endedAt", endedAt)
                .put("fingerprint", fingerprint)
            )
            val trimmed = JSONArray()
            for (i in (history.length() - MAX_SESSIONS).coerceAtLeast(0) until history.length()) {
                trimmed.put(history.getJSONObject(i))
            }
            prefs.edit().putString(HISTORY, trimmed.toString()).apply()
        }
        return AutomateThisSession(startedAt, endedAt, observations)
    }

    fun matchingHistoryCount(context: Context, fingerprint: String): List<Long> {
        val history = runCatching {
            JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(HISTORY, "[]"))
        }.getOrElse { JSONArray() }
        return (0 until history.length()).mapNotNull { index ->
            history.optJSONObject(index)?.takeIf { it.optString("fingerprint") == fingerprint }
                ?.optLong("startedAt")?.takeIf { it > 0L }
        }.sorted()
    }

    private fun observationJson(packageName: String, eventType: String, className: String, viewId: String) =
        JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("packageName", packageName.take(180))
            .put("eventType", eventType.take(20))
            .put("className", className.take(180))
            .put("viewId", viewId.take(240))

    private fun prunePassiveEvents(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cutoff = System.currentTimeMillis() - retentionDays(context) * 24L * 60L * 60L * 1000L
        val source = runCatching { JSONArray(prefs.getString(PASSIVE_EVENTS, "[]")) }.getOrElse { JSONArray() }
        val kept = JSONArray()
        for (i in 0 until source.length()) {
            val item = source.optJSONObject(i) ?: continue
            if (item.optLong("timestamp") >= cutoff) kept.put(item)
        }
        val bounded = JSONArray()
        for (i in (kept.length() - MAX_PASSIVE_EVENTS).coerceAtLeast(0) until kept.length()) {
            bounded.put(kept.getJSONObject(i))
        }
        prefs.edit().putString(PASSIVE_EVENTS, bounded.toString()).apply()
    }

    private fun decode(raw: String?): List<AutomateThisObservation> {
        val array = runCatching { JSONArray(raw ?: "[]") }.getOrElse { JSONArray() }
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            AutomateThisObservation(
                timestamp = item.optLong("timestamp"),
                packageName = item.optString("packageName"),
                eventType = item.optString("eventType"),
                className = item.optString("className"),
                viewId = item.optString("viewId")
            )
        }
    }
}
