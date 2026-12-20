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
            val idValue = block.opt("id")
            require(idValue is String && idValue.isNotBlank()) {
                "Block at index $index must have a non-empty string ID."
            }
            val id = idValue as String
            require(ids.add(id)) { "Duplicate block ID: $id" }
            val typeValue = block.opt("type")
            require(typeValue is String && typeValue.isNotBlank()) {
                "Block '$id' must have a non-empty string type."
            }
            val sourceType = typeValue as String
            val configValue = block.opt("config")
            require(!block.has("config") || configValue is JSONObject) {
                "Block '$id' config must be a JSON object."
            }
            val config = configValue as? JSONObject ?: JSONObject()
            val label = optionalString(block, "label", sourceType)
            val mapped = mapBlock(sourceType, config)
            if (mapped == null) {
                val knownReason = knownButUnverifiedReason(sourceType)
                diagnostics += AutomateJsonDiagnostic(
                    AutomateJsonDiagnostic.Severity.BLOCKING,
                    id,
                    if (knownReason == null) "UNSUPPORTED_BLOCK" else "KNOWN_BLOCK_SEMANTICS_UNVERIFIED",
                    knownReason ?: "No verified MAINO EVOLVE mapping exists for '$sourceType'. The block is retained as opaque data."
                )
                nodes += AutomationNode(
                    id = id,
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    title = label,
                    config = jsonObjectToStrings(config) + mapOf(
                        "unmappedType" to sourceType,
                        "sourceConfigJson" to config.toString()
                    )
                )
            } else {
                nodes += AutomationNode(
                    id = id,
                    type = mapped.first,
                    title = label.ifBlank { mapped.first.displayName },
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

        val connectionsValue = root.opt("connections")
        require(!root.has("connections") || connectionsValue is JSONArray) {
            "Flow connections must be a JSON array."
        }
        val connectionsJson = connectionsValue as? JSONArray ?: JSONArray()
        require(connectionsJson.length() <= AutomationFlowCodec.MAX_CONNECTIONS) {
            "JSON flow exceeds the connection limit."
        }
        val connections = ArrayList<AutomationConnection>(connectionsJson.length())
        for (index in 0 until connectionsJson.length()) {
            val edge = connectionsJson.optJSONObject(index)
                ?: throw IllegalArgumentException("Connection at index $index is not an object.")
            val fromValue = edge.opt("fromBlockId")
            val toValue = edge.opt("toBlockId")
            require(fromValue is String && toValue is String) {
                "Connection at index $index must contain string fromBlockId and toBlockId values."
            }
            val from = fromValue as String
            val to = toValue as String
            require(from in ids && to in ids) {
                "Connection at index $index references a missing block."
            }
            val branchValue = edge.opt("branch")
            require(branchValue == null || branchValue is String) {
                "Connection at index $index branch must be a string."
            }
            val originalBranch = branchValue as? String ?: "DEFAULT"
            val branch = originalBranch.uppercase()
            val port = when (branch) {
                "DEFAULT", "OK", "NEXT" -> "NEXT"
                "YES", "TRUE" -> "YES"
                "NO", "FALSE" -> "NO"
                "ERR", "ERROR" -> "ERROR"
                else -> {
                    diagnostics += AutomateJsonDiagnostic(
                        AutomateJsonDiagnostic.Severity.WARNING, from, "UNKNOWN_BRANCH",
                        "Branch '$branch' is not recognized and is shown as NEXT in the editor; the original branch remains available in the preserved source JSON."
                    )
                    "NEXT"
                }
            }
            connections += AutomationConnection(from, port, to, sourceBranch = originalBranch)
        }

        val versionValue = if (root.has("formatVersion")) root.opt("formatVersion") else root.opt("version")
        require(versionValue == null || versionValue is Int || versionValue is Long) {
            "Automate JSON format version must be an integer."
        }
        val versionLong = (versionValue as? Number)?.toLong()
        require(versionLong == null || versionLong in 0L..Int.MAX_VALUE.toLong()) {
            "Automate JSON format version is outside the supported range."
        }
        val version = versionLong?.toInt()
        if (version == null) diagnostics += AutomateJsonDiagnostic(
            AutomateJsonDiagnostic.Severity.WARNING, null, "VERSION_MISSING",
            "No formatVersion/version field was supplied; compatibility cannot be version-qualified."
        )
        val flow = AutomationFlow(
            id = optionalString(root, "id", "imported-automate-json").ifBlank { "imported-automate-json" },
            name = optionalString(root, "title", "Imported Automate JSON Flow").ifBlank { "Imported Automate JSON Flow" },
            nodes = nodes,
            connections = connections,
            variables = run {
                val variablesValue = root.opt("variables")
                require(!root.has("variables") || variablesValue is JSONObject) {
                    "Flow variables must be a JSON object."
                }
                (variablesValue as? JSONObject)?.let(::jsonObjectToStrings) ?: emptyMap()
            },
            constraints = listOf("SOURCE_JSON_PRESERVED", "SOURCE_VERSION=${version ?: "UNKNOWN"}"),
            sourceFormat = "LLAMALAB_AUTOMATE_JSON_INTERCHANGE",
            sourceVersion = version?.toString() ?: "unknown",
            sourcePayload = rawJson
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
            // Toast and app-start have similar native actions, but their source
            // intent, display/launch flags and platform behaviour are not yet
            // translated exactly. Keep them opaque until a semantic adapter exists.
            // Wi-Fi state mutation is intentionally not mapped to an executable action.
            else -> null
        }
    }

    private fun knownButUnverifiedReason(type: String): String? = when (type) {
        "toastShow" -> "Automate Toast Show is recognized, but toast timing, gravity and presentation semantics are not yet translated exactly. The block remains opaque and non-executable."
        "appStart" -> "Automate App Start is recognized, but launch intent, flags and Android background-launch semantics are not yet translated exactly. The block remains opaque and non-executable."
        "wifiSetState" -> "Automate Wi-Fi state mutation is recognized, but Android-version and device-policy restrictions prevent a verified equivalent action. The block remains opaque and non-executable."
        else -> null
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

    private fun optionalString(obj: JSONObject, key: String, default: String): String {
        if (!obj.has(key)) return default
        val value = obj.opt(key)
        require(value is String) { "Field " + key + " must be a string when present." }
        return value
    }

    private fun jsonObjectToStrings(obj: JSONObject): Map<String, String> =
        obj.keys().asSequence().associateWith { key -> obj.opt(key)?.toString() ?: "null" }

    companion object {
        private const val MAX_JSON_BYTES = 5 * 1024 * 1024
    }
}
