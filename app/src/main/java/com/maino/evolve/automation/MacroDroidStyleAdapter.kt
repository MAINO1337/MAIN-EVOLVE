package com.maino.evolve.automation

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Native MacroDroid-inspired macro interchange. This is not MacroDroid's
 * encrypted full-backup format; it maps trigger/action/constraint concepts
 * into EVOLVE's editable graph model.
 */
object MacroDroidStyleAdapter {
    fun importMacroJson(raw: String): AutomationFlow {
        val root = JSONObject(raw)
        // Our own v2 interchange embeds the canonical graph for lossless round-trip.
        // Third-party MacroDroid-like JSON without this field uses the conservative mapper below.
        root.optJSONObject("mainoFlow")?.let { return AutomationFlowCodec.decode(it.toString()) }
        val name = root.optString("name", "Imported macro")
        val triggerName = root.optString("trigger", "MANUAL")
        val trigger = AutomationNode(
            type = mapTrigger(triggerName),
            title = triggerName,
            config = mapOf("sourceTrigger" to triggerName)
        )
        val constraints = mutableListOf<AutomationNode>()
        val actions = mutableListOf<AutomationNode>()
        appendItems(root.optJSONArray("constraints"), constraints, true)
        appendItems(root.optJSONArray("actions"), actions, false)
        val end = AutomationNode(type = AutomationBlockType.END)
        val nodes = listOf(trigger) + constraints + actions + end
        val connections = mutableListOf<AutomationConnection>()
        if (constraints.isEmpty()) {
            connections += AutomationConnection(trigger.id, "NEXT", actions.firstOrNull()?.id ?: end.id)
        } else {
            connections += AutomationConnection(trigger.id, "NEXT", constraints.first().id)
            constraints.forEachIndexed { index, condition ->
                val successTarget = constraints.getOrNull(index + 1)?.id ?: actions.firstOrNull()?.id ?: end.id
                connections += AutomationConnection(condition.id, "YES", successTarget)
                connections += AutomationConnection(condition.id, "NO", end.id)
            }
        }
        actions.forEachIndexed { index, action ->
            connections += AutomationConnection(action.id, "NEXT", actions.getOrNull(index + 1)?.id ?: end.id)
        }
        return AutomationFlow(
            id = UUID.randomUUID().toString(),
            name = name,
            nodes = nodes,
            connections = connections,
            sourceFormat = "MACRODROID_STYLE_JSON"
        )
    }

    fun exportMacroJson(flow: AutomationFlow): String {
        val trigger = flow.nodes.firstOrNull { it.type.family == "TRIGGER" }
        val actions = JSONArray()
        val constraints = JSONArray()
        flow.nodes.filter { it.type.family != "TRIGGER" && it.type != AutomationBlockType.END }.forEach { node ->
            val item = JSONObject().put("type", node.type.name).put("name", node.title)
            node.config.forEach { (key, value) -> item.put(key, value) }
            if (node.type.family == "CONDITION") constraints.put(item) else actions.put(item)
        }
        return JSONObject()
            .put("format", "MAINO_MACRO_INTERCHANGE")
            .put("version", 2)
            .put("name", flow.name)
            .put("trigger", trigger?.config?.get("sourceTrigger") ?: trigger?.type?.name ?: "MANUAL")
            .put("actions", actions)
            .put("constraints", constraints)
            .put("mainoFlow", JSONObject(AutomationFlowCodec.encode(flow)))
            .toString(2)
    }

    private fun appendItems(items: JSONArray?, nodes: MutableList<AutomationNode>, constraints: Boolean) {
        if (items == null) return
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val typeName = item.optString("type", item.optString("name", "ACTION"))
            val parsedType = runCatching { AutomationBlockType.valueOf(typeName) }.getOrNull()
            val type = parsedType ?: AutomationBlockType.OPAQUE_IMPORTED
            val config = item.keys().asSequence()
                .filter { it !in setOf("type", "name") }
                .associateWith { item.optString(it) } + if (parsedType == null) {
                    mapOf("sourceMacroType" to typeName, "rawMacroItem" to item.toString())
                } else emptyMap()
            nodes += AutomationNode(
                type = type,
                title = item.optString("name", type.displayName),
                config = config
            )
        }
    }

    private fun mapTrigger(value: String): AutomationBlockType = when (value.uppercase()) {
        "WIFI_CONNECTED", "WIFI CONNECTED" -> AutomationBlockType.WIFI_CONNECTED
        "WIFI_DISCONNECTED", "WIFI DISCONNECTED" -> AutomationBlockType.WIFI_DISCONNECTED
        "BATTERY_CHANGED", "BATTERY" -> AutomationBlockType.BATTERY_CHANGED
        "POWER_CONNECTED", "POWER CONNECTED" -> AutomationBlockType.POWER_CONNECTED
        "SCREEN_STATE" -> AutomationBlockType.SCREEN_STATE
        "TIME_OF_DAY", "TIME" -> AutomationBlockType.TIME_OF_DAY
        "APP_FOREGROUND" -> AutomationBlockType.APP_FOREGROUND
        "NOTIFICATION_RECEIVED" -> AutomationBlockType.NOTIFICATION_RECEIVED
        else -> AutomationBlockType.TRIGGER
    }
}
