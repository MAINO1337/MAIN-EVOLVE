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
    private const val MAX_EVENTS = 500
    private const val MAX_SESSIONS = 20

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
        if (!prefs.getBoolean(ACTIVE, false)) return
        val array = runCatching { JSONArray(prefs.getString(EVENTS, "[]")) }.getOrElse { JSONArray() }
        if (array.length() >= MAX_EVENTS) return
        val item = JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("packageName", packageName.take(180))
            .put("eventType", eventType.take(20))
            .put("className", className.take(180))
            .put("viewId", viewId.take(240))
        array.put(item)
        prefs.edit().putString(EVENTS, array.toString()).apply()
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
