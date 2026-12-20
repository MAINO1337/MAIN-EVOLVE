package com.maino.evolve.automation

import org.json.JSONArray
import org.json.JSONObject

/**
 * Imports the documented JSON interchange shape supplied for compatibility work.
 * This is deliberately NOT an LAFl binary decoder.
 */
data class AutomateJsonDiagnostic(
    val severity: Severity,
    val blockId: String?,
    val code: String,
    val message: String
) {
    enum class Severity { INFO, WARNING, BLOCKING }
}

data class AutomateJsonImport(
    val flow: AutomationFlow,
    val diagnostics: List<AutomateJsonDiagnostic>,
    val sourceVersion: Int?,
    val originalJson: String
) {
    val requiresAcknowledgement: Boolean
        get() = diagnostics.any { it.severity == AutomateJsonDiagnostic.Severity.BLOCKING }

    /** Explicit acknowledgement is necessary but never overrides structural validation. */
    fun mayRunInSandbox(acknowledged: Boolean): Boolean {
        if (requiresAcknowledgement && !acknowledged) return false
        if (flow.nodes.any { it.type == AutomationBlockType.OPAQUE_IMPORTED }) return false
        return AutomationFlowValidator().validate(flow).valid
    }
}

class AutomateJsonCompatibilityAdapter {
    fun import(rawJson: String): AutomateJsonImport {
        require(rawJson.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) {
            "Automate JSON import exceeds the 5 MB limit."
        }
        val root = JSONObject(rawJson)
        val blocks = root.optJSONArray("blocks")
            ?: throw IllegalArgumentException("JSON flow is missing its blocks array.")
        require(blocks.length() in 1..AutomationFlowCodec.MAX_BLOCKS) {
            "JSON flow must contain 1–${AutomationFlowCodec.MAX_BLOCKS} blocks."
        }

        val diagnostics = mutableListOf<AutomateJsonDiagnostic>()
        val nodes = ArrayList<AutomationNode>(blocks.length())
        val ids = HashSet<String>()
        for (index in 0 until blocks.length()) {
            val block = blocks.optJSONObject(index)
                ?: throw IllegalArgumentException("Block at index $index is not an object.")
            val id = block.optString("id").takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Block at index $index has no ID.")
            require(ids.add(id)) { "Duplicate block ID: $id" }
            val sourceType = block.optString("type").takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Block '$id' has no type.")
            val configValue = block.opt("config")
            require(!block.has("config") || configValue is JSONObject) {
                "Block '$id' config must be a JSON object."
            }
            val config = configValue as? JSONObject ?: JSONObject()
            val mapped = mapBlock(sourceType, config)
            if (mapped == null) {
                diagnostics += AutomateJsonDiagnostic(
                    AutomateJsonDiagnostic.Severity.BLOCKING, id, "UNSUPPORTED_BLOCK",
                    "No verified MAINO EVOLVE mapping exists for '$sourceType'. The block is retained as opaque data."
                )
                nodes += AutomationNode(
                    id = id,
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    title = block.optString("label", sourceType),
                    config = jsonObjectToStrings(config) + mapOf(
                        "unmappedType" to sourceType,
                        "sourceConfigJson" to config.toString()
                    )
                )
            } else {
                nodes += AutomationNode(
                    id = id,
                    type = mapped.first,
                    title = block.optString("label", mapped.first.displayName),
                    config = mapped.second
                )
                val compatibilityWarning = mapped.third
                if (compatibilityWarning != null) {
                    diagnostics += AutomateJsonDiagnostic(
                        AutomateJsonDiagnostic.Severity.WARNING, id, "PARTIAL_COMPAT", compatibilityWarning
                    )
                }
            }
        }

        val connectionsJson = root.optJSONArray("connections") ?: JSONArray()
        require(connectionsJson.length() <= AutomationFlowCodec.MAX_CONNECTIONS) {
            "JSON flow exceeds the connection limit."
        }
        val connections = ArrayList<AutomationConnection>(connectionsJson.length())
        for (index in 0 until connectionsJson.length()) {
            val edge = connectionsJson.optJSONObject(index)
                ?: throw IllegalArgumentException("Connection at index $index is not an object.")
            val from = edge.optString("fromBlockId")
            val to = edge.optString("toBlockId")
            require(from in ids && to in ids) {
                "Connection at index $index references a missing block."
            }
            val branch = edge.optString("branch", "DEFAULT").uppercase()
            val port = when (branch) {
                "DEFAULT", "OK", "NEXT" -> "NEXT"
                "YES", "TRUE" -> "YES"
                "NO", "FALSE" -> "NO"
                "ERR", "ERROR" -> "ERROR"
                else -> {
                    diagnostics += AutomateJsonDiagnostic(
                        AutomateJsonDiagnostic.Severity.WARNING, from, "UNKNOWN_BRANCH",
                        "Branch '$branch' was preserved as source metadata but mapped to NEXT for the editor."
                    )
                    "NEXT"
                }
            }
            connections += AutomationConnection(from, port, to)
        }

        val version = root.optInt("formatVersion", root.optInt("version", -1))
            .takeIf { it >= 0 }
        if (version == null) diagnostics += AutomateJsonDiagnostic(
            AutomateJsonDiagnostic.Severity.WARNING, null, "VERSION_MISSING",
            "No formatVersion/version field was supplied; compatibility cannot be version-qualified."
        )
        val flow = AutomationFlow(
            id = root.optString("id").ifBlank { "imported-automate-json" },
            name = root.optString("title").ifBlank { "Imported Automate JSON Flow" },
            nodes = nodes,
            connections = connections,
            variables = root.optJSONObject("variables")?.let(::jsonObjectToStrings) ?: emptyMap(),
            constraints = listOf("SOURCE_JSON_PRESERVED", "SOURCE_VERSION=${version ?: "UNKNOWN"}"),
            sourceFormat = "LLAMALAB_AUTOMATE_JSON_INTERCHANGE",
            sourceVersion = version?.toString() ?: "unknown"
        )
        val validation = AutomationFlowValidator().validate(flow)
        validation.issues.forEach { issue ->
            diagnostics += AutomateJsonDiagnostic(
                AutomateJsonDiagnostic.Severity.BLOCKING, issue.nodeId, issue.code, issue.message
            )
        }
        return AutomateJsonImport(flow, diagnostics, version, rawJson)
    }

    private fun mapBlock(type: String, config: JSONObject): Triple<AutomationBlockType, Map<String, String>, String?>? {
        val values = jsonObjectToStrings(config)
        return when (type) {
            "flowBegin" -> Triple(AutomationBlockType.TRIGGER, values + ("event" to "MANUAL"), null)
            "delay" -> Triple(AutomationBlockType.WAIT, values + ("durationMs" to durationMillis(config)), null)
            "toastShow" -> Triple(AutomationBlockType.SHOW_NOTIFICATION, values + ("message" to config.optString("message")), "Toast presentation is mapped to a notification-style sandbox action; visual equivalence is not guaranteed.")
            "appStart" -> Triple(AutomationBlockType.OPEN_APP, values, "Android package visibility and background-launch restrictions may prevent execution.")
            // Wi-Fi state mutation is intentionally not mapped to an executable action.
            else -> null
        }
    }

    private fun durationMillis(config: JSONObject): String {
        val raw = config.opt("duration")
        val seconds = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
                ?: throw IllegalArgumentException("Automate delay duration must be a valid number of seconds.")
            else -> throw IllegalArgumentException("Automate delay block is missing its duration in seconds.")
        }
        require(seconds.isFinite() && seconds >= 0.0 &&
            seconds <= Long.MAX_VALUE.toDouble() / 1000.0) {
            "Automate delay duration must be finite, non-negative, and representable in milliseconds."
        }
        return (seconds * 1000.0).toLong().toString()
    }

    private fun jsonObjectToStrings(obj: JSONObject): Map<String, String> =
        obj.keys().asSequence().associateWith { key -> obj.opt(key)?.toString() ?: "null" }

    companion object {
        private const val MAX_JSON_BYTES = 5 * 1024 * 1024
    }
}
