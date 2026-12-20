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
        flow.sourcePayload?.let { root.put("sourcePayload", it) }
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
            val encodedEdge = JSONObject()
                .put("from", edge.fromNodeId)
                .put("port", edge.fromPort)
                .put("to", edge.toNodeId)
            edge.sourceBranch?.let { encodedEdge.put("sourceBranch", it) }
            connections.put(encodedEdge)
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
        require(root.opt("format") is String && root.optString("format") == FORMAT) {
            "Unsupported native flow format."
        }
        val versionValue = root.opt("version")
        require((versionValue is Int || versionValue is Long) &&
            (versionValue as Number).toLong() == VERSION.toLong()) {
            "Unsupported or malformed MAINO flow version."
        }
        val flowId = root.opt("id")
        val flowName = root.opt("name")
        val sourceFormat = root.opt("sourceFormat")
        val sourceVersion = root.opt("sourceVersion")
        val sourcePayload = root.opt("sourcePayload")
        require((flowId == null || flowId is String) &&
            (flowName == null || flowName is String) &&
            (sourceFormat == null || sourceFormat is String) &&
            (sourceVersion == null || sourceVersion is String) &&
            (sourcePayload == null || sourcePayload is String)) {
            "Native flow identity, source metadata and source payload must be strings."
        }
        val nodesValue = root.opt("nodes")
        require(nodesValue is JSONArray) { "Native flow nodes must be a JSON array." }
        val nodesJson = nodesValue as JSONArray
        require(nodesJson.length() in 1..MAX_BLOCKS) { "A flow must contain 1–250 blocks." }
        val nodes = (0 until nodesJson.length()).map { index ->
            val item = nodesJson.getJSONObject(index)
            val idValue = item.opt("id")
            require(idValue is String && idValue.isNotBlank()) {
                "Native flow node at index $index must have a non-empty string ID."
            }
            val typeValue = item.opt("type")
            require(typeValue is String && typeValue.isNotBlank()) {
                "Native flow node at index $index must have a non-empty string type."
            }
            val rawType = typeValue as String
            val type = runCatching { AutomationBlockType.valueOf(rawType) }
                .getOrElse { AutomationBlockType.OPAQUE_IMPORTED }
            val titleValue = item.opt("title")
            require(titleValue == null || titleValue is String) {
                "Native flow node '$idValue' title must be a string."
            }
            val configValue = item.opt("config")
            require(!item.has("config") || configValue is JSONObject) {
                "Native flow node '$idValue' config must be a JSON object."
            }
            val configJson = configValue as? JSONObject ?: JSONObject()
            val config = configJson.keys().asSequence().associateWith { configJson.optString(it) } +
                if (type == AutomationBlockType.OPAQUE_IMPORTED && rawType != AutomationBlockType.OPAQUE_IMPORTED.name) {
                    mapOf("unmappedType" to rawType)
                } else emptyMap()
            AutomationNode(
                id = idValue as String,
                type = type,
                title = titleValue as? String ?: type.displayName,
                config = config
            )
        }
        val edgesValue = root.opt("connections")
        require(!root.has("connections") || edgesValue is JSONArray) {
            "Native flow connections must be a JSON array."
        }
        val edgesJson = edgesValue as? JSONArray ?: JSONArray()
        require(edgesJson.length() <= MAX_CONNECTIONS) { "A flow cannot contain more than 750 connections." }
        val edges = (0 until edgesJson.length()).map { index ->
            val item = edgesJson.optJSONObject(index)
                ?: throw IllegalArgumentException("Native flow connection at index $index must be an object.")
            val from = item.opt("from")
            val to = item.opt("to")
            val port = item.opt("port")
            val sourceBranch = item.opt("sourceBranch")
            require(from is String && to is String &&
                (port == null || port is String) &&
                (sourceBranch == null || sourceBranch is String)) {
                "Native flow connection at index $index contains malformed endpoint or port metadata."
            }
            AutomationConnection(
                from as String,
                port as? String ?: "NEXT",
                to as String,
                sourceBranch as? String
            )
        }
        val variablesValue = root.opt("variables")
        require(!root.has("variables") || variablesValue is JSONObject) {
            "Native flow variables must be a JSON object."
        }
        val variablesJson = variablesValue as? JSONObject ?: JSONObject()
        require(variablesJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 variables." }
        val variables = variablesJson.keys().asSequence().associateWith { variablesJson.optString(it) }
        val constraintsValue = root.opt("constraints")
        require(!root.has("constraints") || constraintsValue is JSONArray) {
            "Native flow constraints must be a JSON array."
        }
        val constraintsJson = constraintsValue as? JSONArray ?: JSONArray()
        require(constraintsJson.length() <= MAX_BLOCKS) { "A flow cannot contain more than 250 constraints." }
        val constraints = (0 until constraintsJson.length()).map { index ->
            constraintsJson.opt(index) as? String
                ?: throw IllegalArgumentException("Native flow constraint at index $index must be a string.")
        }
        return AutomationFlow(
            id = flowId as? String ?: "",
            name = flowName as? String ?: "Imported flow",
            nodes = nodes,
            connections = edges,
            variables = variables,
            constraints = constraints,
            sourceFormat = sourceFormat as? String ?: FORMAT,
            sourceVersion = sourceVersion as? String ?: VERSION.toString(),
            sourcePayload = sourcePayload as? String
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
