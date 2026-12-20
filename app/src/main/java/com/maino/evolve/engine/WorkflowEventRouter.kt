package com.maino.evolve.engine

import android.content.Context
import android.util.Log
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.WorkflowApprovalRepository
import kotlinx.coroutines.flow.first

/**
 * Converts durable observation events into queued workflow executions.
 * Trigger matching is deliberately explicit: unknown or malformed events never fan out.
 */
object WorkflowEventRouter {
    private const val MAX_ATTRIBUTE_LENGTH = 4_096
    private const val MAX_ATTRIBUTE_COUNT = 32

    fun matches(
        triggerType: AutomationBlockType,
        config: Map<String, String>,
        eventType: String,
        attributes: String
    ): Boolean {
        if (eventType.isBlank() || eventType.length > 96) return false
        val fields = parseAttributes(attributes) ?: return false
        fun configured(key: String) = config[key]?.trim().orEmpty()
        fun exactFilter(configKey: String, vararg attributeKeys: String): Boolean {
            val expected = configured(configKey)
            if (expected.isBlank()) return true
            val actual = attributeKeys.firstNotNullOfOrNull { fields[it.lowercase()] }
            return actual != null && actual == expected
        }

        fun networkStateFiltersMatch(): Boolean {
            for (key in listOf("wifi", "validated", "metered")) {
                val expected = configured(key).takeIf { it.isNotBlank() } ?: continue
                val expectedBoolean = expected.toBooleanStrictOrNull() ?: return false
                val actualBoolean = fields[key]?.toBooleanStrictOrNull() ?: return false
                if (actualBoolean != expectedBoolean) return false
            }
            return true
        }

        return when (triggerType) {
            AutomationBlockType.NETWORK_AVAILABLE -> eventType == "NETWORK_AVAILABLE" && networkStateFiltersMatch()
            AutomationBlockType.NETWORK_LOST -> eventType == "NETWORK_LOST" && networkStateFiltersMatch()
            AutomationBlockType.NETWORK_VALIDATED -> eventType == "NETWORK_VALIDATED" && networkStateFiltersMatch()
            AutomationBlockType.NETWORK_UNVALIDATED -> eventType == "NETWORK_UNVALIDATED" && networkStateFiltersMatch()
            AutomationBlockType.WIFI_CONNECTED ->
                eventType == "WIFI_CONNECTED" && exactFilter("ssid", "ssid", "wifissid")
            AutomationBlockType.WIFI_DISCONNECTED ->
                eventType == "WIFI_DISCONNECTED" && exactFilter("ssid", "ssid", "wifissid")
            AutomationBlockType.BATTERY_CHANGED -> {
                if (eventType != "BATTERY_STATE" && eventType != "BATTERY_CHANGED") return false
                val minimum = configured("minimumPercent").takeIf { it.isNotBlank() }?.toIntOrNull()
                val maximum = configured("maximumPercent").takeIf { it.isNotBlank() }?.toIntOrNull()
                val plugged = configured("plugged").takeIf { it.isNotBlank() }
                // The observer emits Android's external-power "plugged" state, not
                // BatteryManager's charging status. Reject the unsupported legacy key
                // rather than silently creating a trigger that can never match.
                if (configured("charging").isNotBlank() ||
                    (configured("minimumPercent").isNotBlank() && minimum == null) ||
                    (configured("maximumPercent").isNotBlank() && maximum == null) ||
                    (plugged != null && plugged.toBooleanStrictOrNull() == null) ||
                    (minimum != null && minimum !in 0..100) ||
                    (maximum != null && maximum !in 0..100) ||
                    (minimum != null && maximum != null && minimum > maximum)) return false
                val percent = fields["percent"]?.toIntOrNull()
                if ((minimum != null || maximum != null) &&
                    (percent == null || percent !in 0..100 ||
                        (minimum != null && percent < minimum) ||
                        (maximum != null && percent > maximum))) return false
                plugged == null || fields["plugged"]?.toBooleanStrictOrNull() == plugged.toBooleanStrict()
            }
            AutomationBlockType.POWER_CONNECTED -> eventType == "POWER_CONNECTED"
            AutomationBlockType.POWER_DISCONNECTED -> eventType == "POWER_DISCONNECTED"
            AutomationBlockType.SCREEN_STATE -> {
                val actual = when (eventType) {
                    "SCREEN_ON" -> "ON"
                    "SCREEN_OFF" -> "OFF"
                    else -> return false
                }
                configured("state").isBlank() || configured("state").equals(actual, ignoreCase = true)
            }
            AutomationBlockType.APP_FOREGROUND ->
                eventType == "APP_FOREGROUND" && exactFilter("packageName", "packageName", "package")
            AutomationBlockType.SIGNIFICANT_MOTION -> eventType == "SIGNIFICANT_MOTION"
            AutomationBlockType.DEVICE_PICKUP -> eventType == "DEVICE_PICKUP"
            AutomationBlockType.NOTIFICATION_RECEIVED ->
                eventType == "NOTIFICATION_RECEIVED" &&
                    exactFilter("packageName", "packageName", "package") &&
                    exactFilter("category", "category")
            AutomationBlockType.TRIGGER -> configured("event").equals(eventType, ignoreCase = true)
            else -> false
        }
    }

    /**
     * Trigger nodes in a graph are OR entry points: one matching event should
     * admit the workflow once, even when several trigger nodes match it.
     * This mirrors provider-driven automation engines without changing EVOLVE's
     * canonical graph format.
     */
    fun hasMatchingTrigger(
        nodes: List<AutomationNode>,
        eventType: String,
        attributes: String
    ): AutomationNode? = nodes.asSequence()
        .filter { it.type.family == "TRIGGER" }
        .firstOrNull { matches(it.type, it.config, eventType, attributes) }

    /**
     * Event attributes are a small key=value protocol, not arbitrary input.
     * Reject duplicate keys and oversized payloads rather than allowing ambiguous
     * trigger decisions. Keys are case-insensitive; values remain exact.
     */
    private fun parseAttributes(attributes: String): Map<String, String>? {
        if (attributes.isEmpty()) return emptyMap()
        if (attributes.length > MAX_ATTRIBUTE_LENGTH) return null
        val tokens = attributes.split(';')
        if (tokens.size > MAX_ATTRIBUTE_COUNT) return null
        val fields = linkedMapOf<String, String>()
        for (token in tokens) {
            val index = token.indexOf('=')
            if (index <= 0) return null
            val key = token.substring(0, index).trim().lowercase()
            val value = token.substring(index + 1).trim()
            if (key.isBlank() || key.length > 64 || value.length > 512 || key in fields) return null
            fields[key] = value
        }
        return fields
    }

    suspend fun route(context: Context, eventType: String, attributes: String = "") {
        val supported = setOf(
            "WIFI_CONNECTED", "WIFI_DISCONNECTED", "NETWORK_AVAILABLE", "NETWORK_LOST",
            "NETWORK_VALIDATED", "NETWORK_UNVALIDATED", "BATTERY_STATE", "BATTERY_CHANGED",
            "POWER_CONNECTED", "POWER_DISCONNECTED", "SCREEN_ON", "SCREEN_OFF", "APP_FOREGROUND",
            "NOTIFICATION_RECEIVED", "SIGNIFICANT_MOTION", "DEVICE_PICKUP"
        )
        if (eventType !in supported || attributes.length > MAX_ATTRIBUTE_LENGTH) return
        runCatching {
            val database = EvolveDatabase.getInstance(context.applicationContext)
            val approvalRepository = WorkflowApprovalRepository(
                database.workflowDao(),
                database.workflowApprovalDao()
            )
            val workflows = database.workflowDao().observeAll().first()
            workflows.forEach { record ->
                if (record.status != "APPROVED" || !approvalRepository.isApprovedAndCurrent(record.id)) {
                    return@forEach
                }
                val flow = runCatching { AutomationFlowCodec.decode(record.steps) }
                    .onFailure { error ->
                        Log.w(TAG, "Skipping approved workflow ${record.id}: saved graph could not be decoded.", error)
                    }
                    .getOrNull() ?: return@forEach
                val triggerNode = hasMatchingTrigger(flow.nodes, eventType, attributes)
                    ?: return@forEach
                WorkflowScheduler.enqueue(context, record.id, triggerNode.id)
            }
        }.onFailure { error ->
            // Do not log event attributes: they may contain package/network metadata.
            Log.e(TAG, "Event routing failed for event type $eventType.", error)
        }
    }

    private const val TAG = "WorkflowEventRouter"
}
