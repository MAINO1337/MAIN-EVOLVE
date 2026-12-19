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
            flavor = null,
            expectedVersion = decoded.schemaVersion
        )
        val fatal = schemaErrors.filter { it.severity == com.nexflow.core.flowschema.ValidationError.Severity.ERROR }
        if (fatal.isNotEmpty()) {
            return AutomationImportResult.Unsupported(
                "NexFlow schema validation failed: " +
                    fatal.take(5).joinToString("; ") { "${it.field}: ${it.message}" }
            )
        }
        return runCatching {
            val source = decoded.toDomain(forceDisabled = true)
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
        val directTrigger = sourceTriggers.singleOrNull().takeIf { source.triggerLogic == TriggerLogic.ANY }
        val trigger = if (directTrigger != null) {
            val mappedType = triggerType(directTrigger.type.name, directTrigger.config)
            val config = normalizeTrigger(directTrigger.type.name, mappedType, directTrigger.config)
            AutomationNode(
                id = "nexflow-trigger-${directTrigger.id}",
                type = mappedType,
                title = "NexFlow trigger: ${directTrigger.type.name}",
                config = config + mapOf("sourceType" to directTrigger.type.name, "sourceItemId" to directTrigger.id)
            )
        } else {
            AutomationNode(
                id = "nexflow-trigger-manual-${source.id}",
                type = AutomationBlockType.TRIGGER,
                title = "Manual trigger — original trigger logic needs review",
                config = mapOf(
                    "event" to "MANUAL",
                    "sourceWarning" to "NexFlow used ${source.triggerLogic} trigger logic with ${sourceTriggers.size} triggers. EVOLVE requires one entry trigger; review before enabling."
                )
            )
        }
        nodes += trigger

        val additionalTriggers = if (directTrigger == null) sourceTriggers else emptyList()
        additionalTriggers.forEach { item ->
            nodes += AutomationNode(
                id = "nexflow-extra-trigger-${item.id}",
                type = AutomationBlockType.OPAQUE_IMPORTED,
                title = "Review additional NexFlow trigger: ${item.type.name}",
                config = item.config + mapOf(
                    "sourceType" to item.type.name,
                    "sourceItemId" to item.id,
                    "unmappedType" to "TRIGGER_${item.type.name}",
                    "notExecutable" to "true",
                    "sourceWarning" to "Original multi-trigger logic is preserved but not executable in EVOLVE."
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

        source.actions.sortedBy { it.order }.forEach { action ->
            val raw = action.config + mapOf("sourceType" to action.type.name, "sourceItemId" to action.id)
            val mapped = if (!action.enabled || action.policy != null) {
                AutomationBlockType.OPAQUE_IMPORTED
            } else actionType(action.type, raw)
            val config = if (mapped == AutomationBlockType.OPAQUE_IMPORTED) {
                raw + mapOf(
                    "unmappedType" to "ACTION_${action.type.name}",
                    "notExecutable" to "true",
                    "sourceWarning" to if (!action.enabled) "Source action was disabled." else "Source action policy requires manual review."
                )
            } else normalizeAction(action.type, mapped, raw)
            nodes += AutomationNode(
                id = "nexflow-action-${action.id}",
                type = mapped,
                title = if (mapped == AutomationBlockType.OPAQUE_IMPORTED) "Review unsupported action: ${action.type.name}" else "Action: ${action.type.name}",
                config = config
            )
        }

        val end = AutomationNode(id = "nexflow-end-${source.id}", type = AutomationBlockType.END, title = "End")
        nodes += end
        val connections = nodes.zipWithNext().map { (from, to) -> AutomationConnection(from.id, "NEXT", to.id) }
        val variables = buildMap {
            source.variables.forEach { put(it.name, it.defaultValue) }
            decoded.globalVariables.forEach { put("g:${it.name}", it.defaultValue) }
        }
        val constraints = buildList {
            add("IMPORTED_FLOW_DISABLED")
            add("USER_REVIEW_REQUIRED")
            add("NEXFLOW_SCHEMA_VALIDATED")
            if (sourceTriggers.size > 1 || source.triggerLogic != TriggerLogic.ANY) add("TRIGGER_LOGIC_REQUIRES_REVIEW")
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

    private fun triggerType(type: String, config: Map<String, String>): AutomationBlockType = when (type) {
        "TIME" -> AutomationBlockType.TIME_OF_DAY
        "BATTERY" -> AutomationBlockType.BATTERY_CHANGED
        "WIFI" -> if (config["state"] == "DISCONNECTED") AutomationBlockType.WIFI_DISCONNECTED else AutomationBlockType.WIFI_CONNECTED
        "SCREEN" -> AutomationBlockType.SCREEN_STATE
        "APP_LAUNCH" -> AutomationBlockType.APP_FOREGROUND
        "NOTIFICATION_RECEIVED" -> AutomationBlockType.NOTIFICATION_RECEIVED
        "MANUAL" -> AutomationBlockType.TRIGGER
        else -> AutomationBlockType.TRIGGER
    }

    private fun normalizeTrigger(type: String, mapped: AutomationBlockType, raw: Map<String, String>): Map<String, String> = when (type) {
        "BATTERY" -> raw + when (raw["direction"]) {
            "BELOW" -> mapOf("maximumPercent" to (raw["level"] ?: "0"))
            "ABOVE" -> mapOf("minimumPercent" to (raw["level"] ?: "100"))
            else -> emptyMap()
        }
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
