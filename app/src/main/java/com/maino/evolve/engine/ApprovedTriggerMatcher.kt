package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.data.DeviceEvent

data class TriggerMatch(
    val workflowId: String,
    val triggerNodeId: String,
    val eventId: String,
    val matchedAt: Long
)

/**
 * Matches only an incoming, already-observed local event against an approved
 * flow's trigger definitions. It does not perform actions or schedule work.
 */
class ApprovedTriggerMatcher {
    fun match(flow: AutomationFlow, event: DeviceEvent): List<TriggerMatch> =
        flow.nodes.asSequence()
            .filter { node -> node.type.family == "TRIGGER" }
            .filter { node -> matches(node.type, node.config, event) }
            .map { node -> TriggerMatch(flow.id, node.id, event.id, event.timestamp) }
            .toList()

    private fun matches(
        type: AutomationBlockType,
        config: Map<String, String>,
        event: DeviceEvent
    ): Boolean {
        val expected = when (type) {
            AutomationBlockType.TRIGGER -> config["eventType"]
            AutomationBlockType.WIFI_CONNECTED -> "WIFI_CONNECTED"
            AutomationBlockType.WIFI_DISCONNECTED -> "WIFI_DISCONNECTED"
            AutomationBlockType.BATTERY_CHANGED -> "BATTERY_STATE"
            AutomationBlockType.POWER_CONNECTED -> "POWER_CONNECTED"
            AutomationBlockType.SCREEN_STATE -> config["state"]?.let { "SCREEN_${it.uppercase()}" }
            AutomationBlockType.TIME_OF_DAY -> "TIME_OF_DAY"
            AutomationBlockType.APP_FOREGROUND -> "APP_FOREGROUND"
            else -> null
        } ?: return false
        if (event.type != expected) return false
        val packageName = config["packageName"]
        if (!packageName.isNullOrBlank() && attribute(event.attributes, "package") != packageName) return false
        val source = config["source"]
        if (!source.isNullOrBlank() && event.source != source) return false
        return true
    }

    private fun attribute(attributes: String, key: String): String =
        attributes.split(';').firstNotNullOfOrNull { item ->
            val separator = item.indexOf('=')
            if (separator <= 0 || item.substring(0, separator).trim() != key) null
            else item.substring(separator + 1).trim()
        }.orEmpty()
}
