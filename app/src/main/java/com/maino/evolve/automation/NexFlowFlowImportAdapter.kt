package com.maino.evolve.automation

import com.nexflow.core.automation.model.ActionType
import com.nexflow.core.automation.model.Flow as NexFlow
import com.nexflow.core.automation.model.TriggerLogic
import com.nexflow.core.flowschema.FlowCatalog
import com.nexflow.core.flowschema.FlowJson
import com.nexflow.core.flowschema.FlowSchemaValidator
import com.nexflow.core.flowschema.FlowSerializer
import com.nexflow.data.toDomain
import java.util.Base64
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Imports NexFlow .flow documents through the upstream serializer/schema and maps safe constructs. */
object NexFlowFlowImportAdapter {
    fun importDocument(
        text: String,
        originalBytes: ByteArray,
        catalog: FlowCatalog = FlowCatalog.bundled
    ): AutomationImportResult {
        val decoded = FlowSerializer.decodeAnyVersion(text).getOrElse {
            return AutomationImportResult.Unsupported("NexFlow .flow decode failed: ${it.message ?: "invalid JSON"}")
        }
        val schemaErrors = FlowSchemaValidator.validate(
            flow = decoded,
            catalog = catalog,
            flavor = null
        )
        // Unknown-to-this-catalog action types are preserved as inert opaque nodes below.
        // They must not make an otherwise structurally valid import disappear.
        val preservableActionTypeErrors = schemaErrors.filter { error ->
            val match = Regex("^actions\\[(\\d+)]\\.type$").matchEntire(error.field)
            match != null && decoded.actions.getOrNull(match.groupValues[1].toInt()) != null
        }
        val fatal = schemaErrors.filter {
            it.severity == com.nexflow.core.flowschema.ValidationError.Severity.ERROR &&
                it !in preservableActionTypeErrors
        }
        if (fatal.isNotEmpty()) {
            return AutomationImportResult.Unsupported(
                "NexFlow schema validation failed: " +
                    fatal.take(5).joinToString("; ") { "${it.field}: ${it.message}" }
            )
        }
        return runCatching {
            // The NexFlow domain uses an enum. Decode known action types normally and
            // keep unknown future strings in the original FlowJson for opaque preservation.
            val domainDecoded = decoded.copy(actions = decoded.actions.filter { action ->
                runCatching { ActionType.valueOf(action.type) }.isSuccess
            })
            val source = domainDecoded.toDomain(forceDisabled = true)
            val flow = convert(source, decoded, originalBytes, schemaErrors)
            val validation = AutomationFlowValidator().validate(flow)
            if (!validation.valid) {
                AutomationImportResult.Unsupported(
                    "NexFlow flow could not be mapped safely: " +
                        validation.issues.take(5).joinToString("; ") { it.message }
                )
            } else AutomationImportResult.NativeFlow(flow)
        }.getOrElse {
            AutomationImportResult.Unsupported("NexFlow flow mapping failed: ${it.message ?: it.javaClass.simpleName}")
        }
    }

    private fun convert(
        source: NexFlow,
        decoded: FlowJson,
        originalBytes: ByteArray,
        schemaWarnings: List<com.nexflow.core.flowschema.ValidationError>
    ): AutomationFlow {
        val nodes = mutableListOf<AutomationNode>()
        val sourceTriggers = source.triggers
        val canPreserveAnyTriggerLogic = source.triggerLogic == TriggerLogic.ANY && sourceTriggers.isNotEmpty()
        val mappedTriggers = if (canPreserveAnyTriggerLogic) {
            sourceTriggers.mapNotNull { item ->
                val mappedType = triggerType(item.type.name, item.config) ?: return@mapNotNull null
                val config = normalizeTrigger(item.type.name, mappedType, item.config)
                AutomationNode(
                    id = "nexflow-trigger-${item.id}",
                    type = mappedType,
                    title = "NexFlow trigger: ${item.type.name}",
                    config = config + mapOf("sourceType" to item.type.name, "sourceItemId" to item.id)
                )
            }
        } else emptyList()

        val reviewTriggers = when {
            !canPreserveAnyTriggerLogic -> sourceTriggers
            else -> sourceTriggers.filter { item -> triggerType(item.type.name, item.config) == null }
        }
        val entryTriggers = if (mappedTriggers.isNotEmpty()) mappedTriggers else listOf(
            AutomationNode(
                id = "nexflow-trigger-manual-${source.id}",
                type = AutomationBlockType.TRIGGER,
                title = "Manual trigger — original trigger logic needs review",
                config = mapOf(
                    "event" to "MANUAL",
                    "sourceWarning" to if (source.triggerLogic == TriggerLogic.ALL) {
                        "NexFlow requires ALL trigger semantics. EVOLVE supports independent ANY entry triggers; review before enabling."
                    } else {
                        "No source trigger could be mapped to a native EVOLVE trigger. Review before enabling."
                    }
                )
            )
        )
        nodes += entryTriggers
        reviewTriggers.forEach { item ->
            nodes += AutomationNode(
                id = "nexflow-extra-trigger-${item.id}",
                type = AutomationBlockType.OPAQUE_IMPORTED,
                title = "Review unsupported NexFlow trigger: ${item.type.name}",
                config = item.config + mapOf(
                    "sourceType" to item.type.name,
                    "sourceItemId" to item.id,
                    "unmappedType" to "TRIGGER_${item.type.name}",
                    "notExecutable" to "true",
                    "sourceWarning" to if (source.triggerLogic == TriggerLogic.ALL) {
                        "Original ALL trigger logic is preserved but cannot be executed as an OR entry graph."
                    } else {
                        "EVOLVE does not yet implement this NexFlow trigger or one of its configured filters."
                    }
                )
            )
        }

        source.conditions.forEach { condition ->
            val raw = condition.config + mapOf("sourceType" to condition.type, "sourceItemId" to condition.id)
            val mapped = when (condition.type.uppercase()) {
                "CHARGING" -> AutomationBlockType.CHECK_CHARGING
                "BATTERY_LEVEL" -> AutomationBlockType.CHECK_BATTERY
                "WIFI_CONNECTED" -> if (raw["ssid"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.CHECK_WIFI_SSID
                "TIME_RANGE" -> AutomationBlockType.CHECK_TIME_RANGE
                else -> AutomationBlockType.OPAQUE_IMPORTED
            }
            val config = when (mapped) {
                AutomationBlockType.CHECK_BATTERY -> raw + mapOf("thresholdPercent" to (raw["level"] ?: "20"))
                AutomationBlockType.CHECK_TIME_RANGE -> raw + mapOf(
                    "startTime" to raw["start"].orEmpty(),
                    "endTime" to raw["end"].orEmpty()
                )
                AutomationBlockType.OPAQUE_IMPORTED -> raw + mapOf(
                    "unmappedType" to "CONDITION_${condition.type}",
                    "notExecutable" to "true",
                    "sourceWarning" to "EVOLVE does not yet implement this NexFlow condition."
                )
                else -> raw
            } + if (condition.negate) mapOf("negate" to "true") else emptyMap()
            nodes += AutomationNode(
                id = "nexflow-condition-${condition.id}",
                type = mapped,
                title = if (mapped == AutomationBlockType.OPAQUE_IMPORTED) "Review unsupported condition: ${condition.type}" else "Condition: ${condition.type}",
                config = config
            )
        }

        val domainActionsById = source.actions.associateBy { it.id }
        decoded.actions.sortedBy { it.order }.forEach { action ->
            val domainAction = domainActionsById[action.id]
            val rawConfig = domainAction?.configJson?.entries?.associate { (key, value) ->
                key to ((value as? JsonPrimitive)?.contentOrNull ?: value.toString())
            } ?: action.config.entries.associate { (key, value) ->
                key to ((value as? JsonPrimitive)?.contentOrNull ?: value.toString())
            }
            val raw = rawConfig + mapOf("sourceType" to action.type, "sourceItemId" to action.id)
            val mapped = if (domainAction == null || !action.enabled || action.policy != null) {
                AutomationBlockType.OPAQUE_IMPORTED
            } else actionType(domainAction.type, raw)
            val config = if (mapped == AutomationBlockType.OPAQUE_IMPORTED) {
                raw + mapOf(
                    "unmappedType" to "ACTION_${action.type}",
                    "notExecutable" to "true",
                    "sourceWarning" to when {
                        domainAction == null -> "Source action type is unknown to this build."
                        !action.enabled -> "Source action was disabled."
                        else -> "Source action policy requires manual review."
                    }
                )
            } else normalizeAction(requireNotNull(domainAction).type, mapped, raw)
            nodes += AutomationNode(
                id = "nexflow-action-${action.id}",
                type = mapped,
                title = if (mapped == AutomationBlockType.OPAQUE_IMPORTED) "Review unsupported action: ${action.type}" else "Action: ${action.type}",
                config = config
            )
        }

        val end = AutomationNode(id = "nexflow-end-${source.id}", type = AutomationBlockType.END, title = "End")
        nodes += end
        val entryNodes = nodes.filter { it.type.family == "TRIGGER" }
        val bodyNodes = nodes.filter { it.type.family != "TRIGGER" }
        val connections = if (entryNodes.size > 1) {
            entryNodes.map { entry -> AutomationConnection(entry.id, "NEXT", bodyNodes.first().id) } +
                bodyNodes.zipWithNext().map { (from, to) -> AutomationConnection(from.id, "NEXT", to.id) }
        } else {
            nodes.zipWithNext().map { (from, to) -> AutomationConnection(from.id, "NEXT", to.id) }
        }
        val variables = buildMap {
            source.variables.forEach { put(it.name, it.defaultValue) }
            decoded.globalVariables.forEach { put("g:${it.name}", it.defaultValue) }
        }
        val constraints = buildList {
            add("IMPORTED_FLOW_DISABLED")
            add("USER_REVIEW_REQUIRED")
            add("NEXFLOW_SCHEMA_VALIDATED")
            if (source.triggerLogic != TriggerLogic.ANY) add("TRIGGER_LOGIC_REQUIRES_REVIEW")
            if (schemaWarnings.isNotEmpty()) add("NEXFLOW_SCHEMA_WARNINGS_PRESENT")
            if (nodes.any { it.type == AutomationBlockType.OPAQUE_IMPORTED }) add("UNSUPPORTED_STEPS_PRESERVED_AS_OPAQUE")
        }
        return AutomationFlow(
            id = source.id,
            name = source.name.ifBlank { "Imported NexFlow automation" },
            nodes = nodes,
            connections = connections,
            variables = variables,
            constraints = constraints,
            sourceFormat = "NEXFLOW_FLOW_APACHE2",
            sourceVersion = decoded.schemaVersion.toString(),
            sourcePayloadBase64 = Base64.getEncoder().encodeToString(originalBytes)
        )
    }

    private fun triggerType(type: String, config: Map<String, String>): AutomationBlockType? = when (type) {
        "TIME" -> AutomationBlockType.TIME_OF_DAY
        "BATTERY" -> {
            val charging = config["charging"].orEmpty().uppercase()
            val direction = config["direction"].orEmpty().uppercase()
            val level = config["level"]?.toIntOrNull()
            if (charging in setOf("", "ANY") &&
                direction in setOf("", "ABOVE", "BELOW") &&
                (direction.isBlank() || level?.let { it in 0..100 } == true)
            ) AutomationBlockType.BATTERY_CHANGED else null
        }
        "WIFI" -> when (config["event"]?.uppercase() ?: config["state"]?.uppercase()) {
            "CONNECTED" -> if (config["ssid"].isNullOrBlank()) AutomationBlockType.WIFI_CONNECTED else null
            "DISCONNECTED" -> if (config["ssid"].isNullOrBlank()) AutomationBlockType.WIFI_DISCONNECTED else null
            else -> null
        }
        "SCREEN" -> if (config["event"]?.uppercase() in setOf("ON", "OFF")) {
            AutomationBlockType.SCREEN_STATE
        } else null
        "APP_LAUNCH" -> if (config["package_name"].isNullOrBlank()) null else AutomationBlockType.APP_FOREGROUND
        "NOTIFICATION_RECEIVED" -> if (config["keyword"].isNullOrBlank()) {
            AutomationBlockType.NOTIFICATION_RECEIVED
        } else null
        "MANUAL" -> AutomationBlockType.TRIGGER
        else -> null
    }

    private fun normalizeTrigger(type: String, mapped: AutomationBlockType, raw: Map<String, String>): Map<String, String> = when (type) {
        "BATTERY" -> (raw - "charging") + when (raw["direction"]) {
            "BELOW" -> mapOf("maximumPercent" to (raw["level"] ?: "0"))
            "ABOVE" -> mapOf("minimumPercent" to (raw["level"] ?: "100"))
            else -> emptyMap()
        }
        "WIFI" -> raw
        "SCREEN" -> raw + ("state" to raw["event"].orEmpty())
        "APP_LAUNCH", "NOTIFICATION_RECEIVED" -> raw + ("packageName" to raw["package_name"].orEmpty())
        else -> if (mapped == AutomationBlockType.TRIGGER) raw + ("event" to "MANUAL") else raw
    }

    private fun actionType(type: ActionType, c: Map<String, String>): AutomationBlockType = when (type) {
        ActionType.OPEN_APP -> if (c["package_name"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.OPEN_APP
        ActionType.OPEN_URL -> if (c["url"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.OPEN_URL
        ActionType.NOTIFICATION -> if (c["tap_action"].orEmpty() in setOf("", "NONE")) AutomationBlockType.SHOW_NOTIFICATION else AutomationBlockType.OPAQUE_IMPORTED
        ActionType.TOAST -> if (c["message"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.SHOW_TOAST
        ActionType.DELAY -> if (c["duration_value"]?.toLongOrNull() != null) AutomationBlockType.WAIT else AutomationBlockType.OPAQUE_IMPORTED
        ActionType.SET_VARIABLE -> if (c["variable_name"].isNullOrBlank() || c["variable_name"].orEmpty().startsWith("g:")) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.SET_VARIABLE
        ActionType.BRIGHTNESS_ADJUST -> if (c["level"]?.toIntOrNull()?.let { it in 0..100 } == true && c["brightness_unit"] == "PERCENT") AutomationBlockType.SET_SCREEN_BRIGHTNESS else AutomationBlockType.OPAQUE_IMPORTED
        ActionType.CALL_PHONE -> if (c["number"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.DIAL_NUMBER
        ActionType.SHARE -> if (c["text"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.SHARE_TEXT
        ActionType.VOLUME_ADJUST -> if (c["volume_percent"]?.toIntOrNull()?.let { it in 0..100 } == true) AutomationBlockType.SET_VOLUME else AutomationBlockType.OPAQUE_IMPORTED
        ActionType.WIFI_TOGGLE -> AutomationBlockType.SET_WIFI_STATE
        ActionType.BLUETOOTH_TOGGLE -> AutomationBlockType.SET_BLUETOOTH_STATE
        ActionType.AIRPLANE_TOGGLE -> AutomationBlockType.SET_AIRPLANE_MODE_STATE
        else -> AutomationBlockType.OPAQUE_IMPORTED
    }

    private fun normalizeAction(type: ActionType, mapped: AutomationBlockType, raw: Map<String, String>): Map<String, String> = when (mapped) {
        AutomationBlockType.OPEN_APP -> raw + ("packageName" to raw["package_name"].orEmpty())
        AutomationBlockType.WAIT -> {
            val value = raw["duration_value"]?.toLongOrNull() ?: 0L
            val multiplier = when (raw["duration_unit"]?.uppercase()) {
                "MS" -> 1L
                "SEC" -> 1_000L
                "MIN" -> 60_000L
                else -> 0L
            }
            if (multiplier == 0L) raw + ("notExecutable" to "true")
            else raw + ("durationMs" to (value.coerceIn(0L, 60_000L / multiplier) * multiplier).toString())
        }
        AutomationBlockType.SET_VARIABLE -> raw + ("name" to raw["variable_name"].orEmpty())
        AutomationBlockType.SET_SCREEN_BRIGHTNESS -> {
            val level = raw["level"]?.toIntOrNull() ?: 0
            raw + ("brightness" to ((level.coerceIn(0, 100) * 255) / 100).toString())
        }
        AutomationBlockType.DIAL_NUMBER -> raw + ("phoneNumber" to raw["number"].orEmpty())
        AutomationBlockType.SET_VOLUME -> raw + ("volumePercent" to raw["volume_percent"].orEmpty())
        else -> raw
    }
}
