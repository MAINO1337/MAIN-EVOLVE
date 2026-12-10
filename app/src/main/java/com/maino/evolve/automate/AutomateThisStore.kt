package com.maino.evolve.automate

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

data class AutomateThisObservation(val timestamp: Long, val packageName: String, val eventType: String, val className: String, val viewId: String)
data class AutomateThisSession(val startedAt: Long, val endedAt: Long, val observations: List<AutomateThisObservation>)
data class AutomateThisPassiveMatch(val timestamp: Long, val fingerprint: String, val appPackage: String)

object AutomateThisStore {
    private const val PREFS = "automate_this_observer"
    private const val ACTIVE = "session_active"
    private const val STARTED = "session_started_at"
    private const val EVENTS = "session_events"
    private const val HISTORY = "session_history"
    private const val PASSIVE_ENABLED = "passive_learning_enabled"
    private const val PASSIVE_EVENTS = "passive_events"
    private const val PASSIVE_MATCHES = "passive_matches"
    private const val RETENTION_DAYS = "retention_days"
    private const val MAX_EVENTS = 500
    private const val MAX_PASSIVE_EVENTS = 1_000
    private const val MAX_SESSIONS = 20
    private const val MAX_MATCHES = 50
    private const val DEFAULT_RETENTION_DAYS = 7

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, com.maino.evolve.observer.AutomateThisAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }
    fun isSessionActive(context: Context) = prefs(context).getBoolean(ACTIVE, false)
    fun isPassiveLearningEnabled(context: Context) = prefs(context).getBoolean(PASSIVE_ENABLED, false)
    fun setPassiveLearningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PASSIVE_ENABLED, enabled).apply()
        if (enabled) prunePassiveData(context)
    }
    fun retentionDays(context: Context) = prefs(context).getInt(RETENTION_DAYS, DEFAULT_RETENTION_DAYS).coerceIn(1, 30)
    fun setRetentionDays(context: Context, days: Int) {
        prefs(context).edit().putInt(RETENTION_DAYS, days.coerceIn(1, 30)).apply()
        prunePassiveData(context)
    }
    fun passiveObservationCount(context: Context): Int {
        prunePassiveData(context)
        return readArray(context, PASSIVE_EVENTS).length()
    }
    fun passiveMatches(context: Context): List<AutomateThisPassiveMatch> {
        prunePassiveData(context)
        val array = readArray(context, PASSIVE_MATCHES)
        return (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let {
            AutomateThisPassiveMatch(it.optLong("timestamp"), it.optString("fingerprint"), it.optString("appPackage"))
        }}.sortedByDescending { it.timestamp }
    }
    fun clearPassiveHistory(context: Context) {
        prefs(context).edit().putString(PASSIVE_EVENTS, "[]").putString(PASSIVE_MATCHES, "[]").putString(HISTORY, "[]").apply()
    }
    fun startSession(context: Context): Long {
        val now = System.currentTimeMillis()
        prefs(context).edit().putBoolean(ACTIVE, true).putLong(STARTED, now).putString(EVENTS, "[]").apply()
        return now
    }
    fun record(context: Context, packageName: String, eventType: String, className: String, viewId: String) {
        if (packageName.isBlank() || packageName == context.packageName) return
        val sessionActive = isSessionActive(context)
        if (!sessionActive && !isPassiveLearningEnabled(context)) return
        val event = observationJson(packageName, eventType, className, viewId)
        if (sessionActive) {
            val events = readArray(context, EVENTS)
            if (events.length() < MAX_EVENTS) {
                events.put(event)
                prefs(context).edit().putString(EVENTS, events.toString()).apply()
            }
            return
        }
        val passive = readArray(context, PASSIVE_EVENTS)
        val bounded = JSONArray()
        val start = (passive.length() - MAX_PASSIVE_EVENTS + 1).coerceAtLeast(0)
        for (i in start until passive.length()) bounded.put(passive.getJSONObject(i))
        bounded.put(event)
        prefs(context).edit().putString(PASSIVE_EVENTS, bounded.toString()).apply()
        prunePassiveData(context)
        detectPassiveMatches(context)
    }
    fun finishSession(context: Context): AutomateThisSession {
        val endedAt = System.currentTimeMillis()
        val startedAt = prefs(context).getLong(STARTED, endedAt)
        val observations = decode(readArray(context, EVENTS))
        prefs(context).edit().putBoolean(ACTIVE, false).apply()
        if (observations.isNotEmpty()) {
            val history = readArray(context, HISTORY)
            val sequence = JSONArray()
            observations.forEach { sequence.put(AutomateThisSequenceMatcher.eventKey(it)) }
            history.put(JSONObject().put("startedAt", startedAt).put("endedAt", endedAt)
                .put("fingerprint", AutomateThisInference.fingerprint(observations))
                .put("sequence", sequence).put("appPackage", observations.first().packageName))
            val bounded = JSONArray()
            for (i in (history.length() - MAX_SESSIONS).coerceAtLeast(0) until history.length()) bounded.put(history.getJSONObject(i))
            prefs(context).edit().putString(HISTORY, bounded.toString()).apply()
        }
        return AutomateThisSession(startedAt, endedAt, observations)
    }
    fun matchingHistoryCount(context: Context, fingerprint: String): List<Long> {
        val history = readArray(context, HISTORY)
        return (0 until history.length()).mapNotNull { i ->
            history.optJSONObject(i)?.takeIf { it.optString("fingerprint") == fingerprint }?.optLong("startedAt")?.takeIf { it > 0 }
        }.sorted()
    }
    private fun detectPassiveMatches(context: Context) {
        val events = decode(readArray(context, PASSIVE_EVENTS))
        if (events.isEmpty()) return
        val keys = events.map { AutomateThisSequenceMatcher.eventKey(it) }
        val history = readArray(context, HISTORY)
        val matches = readArray(context, PASSIVE_MATCHES)
        val last = events.last()
        var changed = false
        for (i in 0 until history.length()) {
            val template = history.optJSONObject(i) ?: continue
            val seq = template.optJSONArray("sequence") ?: continue
            val sequence = (0 until seq.length()).map { seq.optString(it) }
            if (!AutomateThisSequenceMatcher.matchesTrailingSequence(keys, sequence)) continue
            val fingerprint = template.optString("fingerprint")
            val duplicate = (0 until matches.length()).any { j ->
                val m = matches.optJSONObject(j)
                m != null && m.optString("fingerprint") == fingerprint && m.optLong("timestamp") == last.timestamp
            }
            if (!duplicate) {
                matches.put(JSONObject().put("timestamp", last.timestamp).put("fingerprint", fingerprint)
                    .put("appPackage", template.optString("appPackage", last.packageName)))
                changed = true
            }
        }
        if (changed) {
            val bounded = JSONArray()
            for (i in (matches.length() - MAX_MATCHES).coerceAtLeast(0) until matches.length()) bounded.put(matches.getJSONObject(i))
            prefs(context).edit().putString(PASSIVE_MATCHES, bounded.toString()).apply()
        }
    }
    private fun prunePassiveData(context: Context) {
        val cutoff = System.currentTimeMillis() - retentionDays(context) * 24L * 60L * 60L * 1000L
        fun filtered(key: String): JSONArray {
            val source = readArray(context, key)
            val kept = JSONArray()
            for (i in 0 until source.length()) {
                val item = source.optJSONObject(i) ?: continue
                if (item.optLong("timestamp") >= cutoff) kept.put(item)
            }
            return kept
        }
        val events = filtered(PASSIVE_EVENTS)
        val bounded = JSONArray()
        for (i in (events.length() - MAX_PASSIVE_EVENTS).coerceAtLeast(0) until events.length()) bounded.put(events.getJSONObject(i))
        prefs(context).edit().putString(PASSIVE_EVENTS, bounded.toString())
            .putString(PASSIVE_MATCHES, filtered(PASSIVE_MATCHES).toString()).apply()
    }
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun readArray(context: Context, key: String): JSONArray =
        runCatching { JSONArray(prefs(context).getString(key, "[]")) }.getOrElse { JSONArray() }
    private fun observationJson(packageName: String, eventType: String, className: String, viewId: String) =
        JSONObject().put("timestamp", System.currentTimeMillis()).put("packageName", packageName.take(180))
            .put("eventType", eventType.take(20)).put("className", className.take(180)).put("viewId", viewId.take(240))
    private fun decode(array: JSONArray): List<AutomateThisObservation> =
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            AutomateThisObservation(item.optLong("timestamp"), item.optString("packageName"),
                item.optString("eventType"), item.optString("className"), item.optString("viewId"))
        }
}
