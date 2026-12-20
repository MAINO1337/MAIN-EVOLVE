package com.maino.evolve.automation

import org.json.JSONArray
import org.json.JSONObject

object AutomationFlowCodec {
    const val FORMAT = "MAINO_FLOW"
    const val VERSION = 1
    const val MAX_BLOCKS = 250
    const val MAX_CONNECTIONS = 750

    fun encode(flow: AutomationFlow): String {
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("id", flow.id)
            .put("name", flow.name)
            .put("sourceFormat", flow.sourceFormat)
            .put("sourceVersion", flow.sourceVersion)
            .put("sourcePayloadBase64", flow.sourcePayloadBase64)
        val nodes = JSONArray()
        flow.nodes.forEach { node ->
            val config = JSONObject()
            node.config.forEach { (key, value) -> config.put(key, value) }
            nodes.put(JSONObject()
                .put("id", node.id)
                .put("type", node.type.name)
                .put("title", node.title)
                .put("config", config))
        }
        val connections = JSONArray()
        flow.connections.forEach { edge ->
            val item = JSONObject()
                .put("from", edge.fromNodeId)
                .put("port", edge.fromPort)
                .put("to", edge.toNodeId)
            edge.sourceBranch?.let { item.put("sourceBranch", it) }
            connections.put(item)
        }
        val variables = JSONObject()
        flow.variables.forEach { (key, value) -> variables.put(key, value) }
        val constraints = JSONArray()
        flow.constraints.forEach { constraints.put(it) }
        root.put("nodes", nodes)
            .put("connections", connections)
            .put("variables", variables)
            .put("constraints", constraints)
        return root.toString()
    }

    fun decode(raw: String): AutomationFlow {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return fromLegacySteps(trimmed)
        val root = JSONObject(trimmed)
        require(root.optString("format") == FORMAT) { "Unsupported native flow format." }
        require(root.optInt("version", -1) in 1..VERSION) { "Unsupported MAINO flow version." }
        val nodesJson = root.optJSONArray("nodes") ?: JSONArray()
        require(nodesJson.length() in 1..MAX_BLOCKS) { "A flow must contain 1–250 blocks." }
        val nodes = (0 until nodesJson.length()).map { index ->
            val item = nodesJson.getJSONObject(index)
            val rawType = item.optString("type", "UNKNOWN")
            val type = runCatching { AutomationBlockType.valueOf(rawType) }
                .getOrElse { AutomationBlockType.OPAQUE_IMPORTED }
            val configJson = item.optJSONObject("config") ?: JSONObject()
            val config = configJson.keys().asSequence().associateWith { configJson.optString(it) } +
                if (type == AutomationBlockType.OPAQUE_IMPORTED && rawType != AutomationBlockType.OPAQUE_IMPORTED.name) {
                    mapOf("unmappedType" to rawType)
                } else emptyMap()
            AutomationNode(
                id = item.optString("id"),
                type = type,
                title = item.optString("title", type.displayName),
                config = config
            )
        }
        val edgesJson = root.optJSONArray("connections") ?: JSONArray()
        require(edgesJson.length() <= MAX_CONNECTIONS) { "A flow cannot contain more than 750 connections." }
        val edges = (0 until edgesJson.length()).map { index ->
            val item = edgesJson.getJSONObject(index)
            AutomationConnection(
                fromNodeId = item.getString("from"),
                fromPort = item.optString("port", "NEXT"),
                toNodeId = item.getString("to"),
                sourceBranch = item.optString("sourceBranch").takeIf { it.isNotBlank() }
            )
        }
        val variablesJson = root.optJSONObject("variables") ?: JSONObject()
        require(variablesJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 variables." }
        val variables = variablesJson.keys().asSequence().associateWith { variablesJson.optString(it) }
        val constraintsJson = root.optJSONArray("constraints") ?: JSONArray()
        require(constraintsJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 constraints." }
        val constraints = (0 until constraintsJson.length()).map { constraintsJson.getString(it) }
        return AutomationFlow(
            id = root.optString("id"),
            name = root.optString("name", "Imported flow"),
            nodes = nodes,
            connections = edges,
            variables = variables,
            constraints = constraints,
            sourceFormat = root.optString("sourceFormat", FORMAT),
            sourceVersion = root.optString("sourceVersion", VERSION.toString()),
            sourcePayloadBase64 = root.optString("sourcePayloadBase64").takeIf { it.isNotBlank() }
        )
    }


    fun fromLegacySteps(raw: String): AutomationFlow {
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val nodes = lines.map { line ->
            val type = when {
                line.startsWith("TRIGGER:") -> AutomationBlockType.TRIGGER
                line == "CHECK_NETWORK" -> AutomationBlockType.CHECK_NETWORK
                line == "CHECK_BATTERY" -> AutomationBlockType.CHECK_BATTERY
                line == "WAIT" -> AutomationBlockType.WAIT
                line == "RECORD_EVENT" -> AutomationBlockType.LOG_EVENT
                line == "END" -> AutomationBlockType.END
                else -> AutomationBlockType.OPAQUE_IMPORTED
            }
            AutomationNode(type = type, title = line, config = mapOf("legacyStep" to line))
        }
        val edges = nodes.zipWithNext().map { (from, to) -> AutomationConnection(from.id, "NEXT", to.id) }
        return AutomationFlow(name = "Migrated legacy workflow", nodes = nodes, connections = edges)
    }
}
