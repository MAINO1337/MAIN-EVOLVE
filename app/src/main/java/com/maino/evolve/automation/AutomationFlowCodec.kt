package com.maino.evolve.automation

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

object AutomationFlowCodec {
    const val FORMAT = "MAINO_FLOW"
    const val VERSION = 1
    const val MAX_BLOCKS = 250
    const val MAX_CONNECTIONS = 750

    private val knownRootKeys = setOf(
        "format", "version", "id", "name", "sourceFormat", "sourceVersion",
        "nodes", "connections", "variables", "constraints"
    )

    fun encode(flow: AutomationFlow): String {
        require(flow.nodes.size in 1..MAX_BLOCKS) { "A flow must contain 1–250 blocks." }
        require(flow.connections.size <= MAX_CONNECTIONS) { "A flow cannot contain more than 750 connections." }
        require(flow.variables.size <= MAX_BLOCKS) { "A flow cannot contain more than 250 variables." }

        val root = JSONObject()
        flow.sourceExtensions.forEach { (key, rawValue) ->
            if (key !in knownRootKeys) root.put(key, parseJsonValue(rawValue))
        }
        root.put("format", FORMAT)
            .put("version", VERSION)
            .put("id", flow.id)
            .put("name", flow.name)
            .put("sourceFormat", flow.sourceFormat)
            .put("sourceVersion", flow.sourceVersion)

        val nodes = JSONArray()
        flow.nodes.forEach { node ->
            val item = node.sourceJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            item.put("id", node.id)
            if (node.type != AutomationBlockType.OPAQUE_IMPORTED || node.sourceJson == null) {
                item.put("type", node.type.name)
            }
            item.put("title", node.title)
            val originalConfig = node.sourceConfigJson?.let { runCatching { JSONObject(it) }.getOrNull() }
            val originalNormalized = originalConfig?.let(::normalizeConfig)
            val comparableConfig = node.config - "unmappedType"
            val config = if (originalConfig != null && originalNormalized == comparableConfig) {
                originalConfig
            } else {
                JSONObject().also { target -> node.config.forEach { (key, value) -> target.put(key, value) } }
            }
            item.put("config", config)
            nodes.put(item)
        }

        val connections = JSONArray()
        flow.connections.forEach { edge ->
            val item = edge.sourceJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            item.put("from", edge.fromNodeId)
                .put("port", edge.fromPort)
                .put("to", edge.toNodeId)
            connections.put(item)
        }

        val originalVariables = flow.sourceVariablesJson?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val variables = if (originalVariables != null) {
            JSONObject().also { target ->
                flow.variables.forEach { (key, value) ->
                    val originalValue = originalVariables.opt(key)
                    if (originalValue != null && originalValue.toString() == value) {
                        target.put(key, originalValue)
                    } else {
                        target.put(key, value)
                    }
                }
            }
        } else {
            JSONObject().also { target -> flow.variables.forEach { (key, value) -> target.put(key, value) } }
        }
        val originalConstraints = flow.sourceConstraintsJson?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }
        val constraints = if (originalConstraints != null && normalizeConstraints(originalConstraints) == flow.constraints) {
            originalConstraints
        } else {
            JSONArray().also { target -> flow.constraints.forEach(target::put) }
        }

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
            val config = normalizeConfig(configJson) +
                if (type == AutomationBlockType.OPAQUE_IMPORTED && rawType != AutomationBlockType.OPAQUE_IMPORTED.name) {
                    mapOf("unmappedType" to rawType)
                } else emptyMap()
            AutomationNode(
                id = item.optString("id"),
                type = type,
                title = item.optString("title", type.displayName),
                config = config,
                sourceJson = item.toString(),
                sourceConfigJson = configJson.toString()
            )
        }
        val edgesJson = root.optJSONArray("connections") ?: JSONArray()
        require(edgesJson.length() <= MAX_CONNECTIONS) { "A flow cannot contain more than 750 connections." }
        val edges = (0 until edgesJson.length()).map { index ->
            val item = edgesJson.getJSONObject(index)
            AutomationConnection(
                item.getString("from"),
                item.optString("port", "NEXT"),
                item.getString("to"),
                item.toString()
            )
        }
        val variablesJson = root.optJSONObject("variables") ?: JSONObject()
        require(variablesJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 variables." }
        val variables = normalizeConfig(variablesJson)
        val constraintsJson = root.optJSONArray("constraints") ?: JSONArray()
        require(constraintsJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 constraints." }
        val constraints = normalizeConstraints(constraintsJson)
        val extensions = root.keys().asSequence()
            .filter { it !in knownRootKeys }
            .associateWith { encodeJsonValue(root.get(it)) }
        return AutomationFlow(
            id = root.optString("id"),
            name = root.optString("name", "Imported flow"),
            nodes = nodes,
            connections = edges,
            variables = variables,
            constraints = constraints,
            sourceFormat = root.optString("sourceFormat", FORMAT),
            sourceVersion = root.optString("sourceVersion", VERSION.toString()),
            sourceExtensions = extensions,
            sourceVariablesJson = variablesJson.toString(),
            sourceConstraintsJson = constraintsJson.toString()
        )
    }

    private fun normalizeConfig(json: JSONObject): Map<String, String> =
        json.keys().asSequence().associateWith { key -> json.get(key).toString() }

    private fun normalizeConstraints(json: JSONArray): List<String> =
        (0 until json.length()).map { index -> json.get(index).toString() }

    private fun encodeJsonValue(value: Any): String = JSONArray().put(value).toString().let { it.substring(1, it.length - 1) }

    private fun parseJsonValue(raw: String): Any = JSONTokener(raw).nextValue()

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
