package com.maino.evolve.automation

import com.nexflow.core.flowschema.ImportWarning
import com.nexflow.core.macrodroid.MdrToFlowConverter
import com.nexflow.core.macrodroid.model.MdrMacro
import com.nexflow.core.macrodroid.parser.MdrParser
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Apache-2.0 NexFlow MacroDroid parser/converter integration. Unsupported items remain opaque. */
object MacroDroidOpenSourceAdapter {
    data class ImportedMacro(val flow: AutomationFlow, val warnings: List<ImportWarning>)
    data class ImportDocumentResult(val imported: List<ImportedMacro>, val rejected: List<String>)

    fun looksLikeMacroDroid(raw: String): Boolean = MdrParser.looksLikeMacroDroid(raw)

    fun importDocument(raw: String, originalBytes: ByteArray): ImportDocumentResult {
        val parsed = MdrParser.parse(raw).getOrThrow()
        val root = JSONObject(raw)
        val macroObjects = root.optJSONArray("macroList")?.objects()
            ?: listOfNotNull(root.optJSONObject("macro"))
        val fullPayload = Base64.getEncoder().encodeToString(originalBytes)
        val usedRawIndices = mutableSetOf<Int>()
        val usedFlowIds = mutableSetOf<String>()
        val imported = parsed.macros.mapIndexed { index, macro ->
            val sourceIndex = macroObjects.indices.firstOrNull { rawIndex ->
                rawIndex !in usedRawIndices &&
                    macroObjects[rawIndex].optLong("m_GUID", 0L) == macro.guid &&
                    macroObjects[rawIndex].optString("m_name") == macro.name
            }
            val sourceMacro = sourceIndex?.let { rawIndex ->
                usedRawIndices += rawIndex
                macroObjects[rawIndex]
            }
            val perMacroPayload = sourceMacro?.let {
                JSONObject().put("macro", it).put("macroExportVersion", root.optInt("macroExportVersion", 1))
                    .toString().toByteArray(Charsets.UTF_8)
            }
            // Keep the exact backup once. Each additional flow retains its own macro payload,
            // avoiding N copies of a potentially 5 MB backup in the local database.
            val payload = if (index == 0 || perMacroPayload == null) fullPayload
                else Base64.getEncoder().encodeToString(perMacroPayload)
            val converted = convert(macro, payload)
            var uniqueId = converted.flow.id
            var duplicateSuffix = 1
            while (!usedFlowIds.add(uniqueId)) {
                uniqueId = converted.flow.id + "-duplicate-" + index + "-" + duplicateSuffix++
            }
            if (uniqueId == converted.flow.id) converted
            else converted.copy(flow = converted.flow.copy(id = uniqueId))
        }
        val rejected = parsed.rejected.map { it.name + ": " + it.message }
        return ImportDocumentResult(imported, rejected)
    }

    private fun JSONArray.objects(): List<JSONObject> = buildList {
        for (i in 0 until length()) optJSONObject(i)?.let(::add)
    }

    private fun convert(macro: MdrMacro, originalBase64: String): ImportedMacro {
        val conversion = MdrToFlowConverter.convert(macro)
        val source = conversion.flow
        val warningsByItem = conversion.warnings.groupBy { it.itemId.orEmpty() }
        fun config(json: JsonObject, sourceType: String, itemId: String): Map<String, String> {
            val values = json.mapValues { (_, value) -> value.asConfigText() }.toMutableMap()
            values["sourceType"] = sourceType
            values["sourceItemId"] = itemId
            val warnings = warningsByItem[itemId].orEmpty()
            if (warnings.isNotEmpty()) values["importWarnings"] = warnings.joinToString(" | ") { w ->
                w.code + if (w.args.isEmpty()) "" else ":" + w.args.joinToString(",")
            }
            return values
        }

        val nodes = mutableListOf<AutomationNode>()
        val edges = mutableListOf<AutomationConnection>()
        val triggers = source.triggers.mapIndexed { i, t ->
            val type = if (i == 0) triggerBlock(t.type, t.config) else AutomationBlockType.OPAQUE_IMPORTED
            var cfg = config(t.config, t.type, t.id)
            if (i == 0) cfg = normalizeTriggerConfig(t.type, type, cfg)
            else cfg = cfg + mapOf(
                "notExecutable" to "true",
                "sourceWarning" to "EVOLVE currently accepts one entry trigger; MacroDroid trigger logic was OR."
            )
            AutomationNode(
                id = "mdr-trigger-" + i + "-" + t.id,
                type = type,
                title = if (i == 0) "MacroDroid trigger: " + t.type else "Additional trigger (review required)",
                config = cfg
            )
        }
        nodes += triggers

        val conditions = source.conditions.map { c ->
            val type = conditionBlock(c.type, c.config)
            var cfg = config(c.config, c.type, c.id)
            if (type == AutomationBlockType.CHECK_BATTERY) {
                cfg = cfg + ("thresholdPercent" to (cfg["level"] ?: "20"))
            }
            AutomationNode(
                id = "mdr-condition-" + c.id,
                type = type,
                title = if (type == AutomationBlockType.OPAQUE_IMPORTED) "Unsupported condition: " + c.type else "Condition: " + c.type,
                config = cfg + if (c.negate) mapOf("negate" to "true") else emptyMap()
            )
        }
        nodes += conditions

        val actions = source.actions.sortedBy { it.order }.map { a ->
            val rawConfig = config(a.config, a.type, a.id)
            val type = if (a.enabled) actionBlock(a.type, rawConfig) else AutomationBlockType.OPAQUE_IMPORTED
            val cfg = if (a.enabled) normalizeActionConfig(a.type, rawConfig) else rawConfig + mapOf(
                "notExecutable" to "true", "sourceWarning" to "Source action was disabled."
            )
            AutomationNode(
                id = "mdr-action-" + a.id,
                type = type,
                title = if (type == AutomationBlockType.OPAQUE_IMPORTED) "Review unsupported action: " + a.type else "Action: " + a.type,
                config = cfg
            )
        }
        nodes += actions

        val end = AutomationNode(id = "mdr-end-" + source.id, type = AutomationBlockType.END, title = "End")
        nodes += end
        val entry = triggers.firstOrNull() ?: AutomationNode(
            id = "mdr-trigger-fallback-" + source.id, type = AutomationBlockType.TRIGGER, title = "Manual trigger",
            config = mapOf("event" to "MANUAL")
        ).also { nodes.add(0, it) }
        val first = triggers.getOrNull(1)?.id ?: conditions.firstOrNull()?.id ?: actions.firstOrNull()?.id ?: end.id
        edges += AutomationConnection(entry.id, "NEXT", first)
        triggers.drop(1).forEachIndexed { i, n ->
            edges += AutomationConnection(n.id, "NEXT", triggers.getOrNull(i + 2)?.id ?: conditions.firstOrNull()?.id ?: actions.firstOrNull()?.id ?: end.id)
        }
        conditions.forEachIndexed { i, n ->
            val next = conditions.getOrNull(i + 1)?.id ?: actions.firstOrNull()?.id ?: end.id
            if (n.type in BRANCH_TYPES) {
                edges += AutomationConnection(n.id, "YES", next)
                edges += AutomationConnection(n.id, "NO", end.id)
            } else edges += AutomationConnection(n.id, "NEXT", next)
        }
        actions.forEachIndexed { i, n ->
            edges += AutomationConnection(n.id, "NEXT", actions.getOrNull(i + 1)?.id ?: end.id)
        }

        val flow = AutomationFlow(
            id = "macrodroid-" + source.id,
            name = source.name.ifBlank { macro.name.ifBlank { "Imported MacroDroid macro" } },
            nodes = nodes, connections = edges,
            sourceFormat = "MACRODROID_MDR_NEXFLOW_APACHE2",
            sourceVersion = "MacroDroid export",
            sourcePayloadBase64 = originalBase64
        )
        return ImportedMacro(flow, conversion.warnings)
    }

    private fun triggerBlock(type: String, c: JsonObject): AutomationBlockType = when (type) {
        "TIME" -> AutomationBlockType.TIME_OF_DAY
        "BATTERY" -> AutomationBlockType.BATTERY_CHANGED
        "WIFI" -> if (c["event"].asText() == "DISCONNECTED") AutomationBlockType.WIFI_DISCONNECTED else AutomationBlockType.WIFI_CONNECTED
        "SCREEN" -> AutomationBlockType.SCREEN_STATE
        "APP_LAUNCH" -> AutomationBlockType.APP_FOREGROUND
        "NOTIFICATION_RECEIVED" -> AutomationBlockType.NOTIFICATION_RECEIVED
        else -> AutomationBlockType.TRIGGER
    }

    private fun normalizeTriggerConfig(sourceType: String, target: AutomationBlockType, raw: Map<String, String>): Map<String, String> = when (sourceType) {
        "BATTERY" -> raw + when (raw["direction"]) {
            "BELOW" -> mapOf("maximumPercent" to (raw["level"] ?: "0"))
            "ABOVE" -> mapOf("minimumPercent" to (raw["level"] ?: "100"))
            else -> emptyMap()
        }
        "APP_LAUNCH", "NOTIFICATION_RECEIVED" ->
            raw + ("packageName" to raw["package_name"].orEmpty())
        "TIME" -> raw
        else -> if (target == AutomationBlockType.TRIGGER) raw + mapOf(
            "event" to "MANUAL",
            "sourceWarning" to "This MacroDroid trigger is preserved but not connected to EVOLVE's event router; manual-run only."
        ) else raw
    }

    private fun conditionBlock(type: String, c: JsonObject): AutomationBlockType = when (type) {
        "CHARGING" -> AutomationBlockType.CHECK_CHARGING
        "BATTERY_LEVEL" -> if (c["direction"].asText() == "BELOW") AutomationBlockType.CHECK_BATTERY else AutomationBlockType.OPAQUE_IMPORTED
        "WIFI_CONNECTED" -> if (c["state"].asText() != "DISCONNECTED") {
            if (!c["ssid"].asText().isNullOrBlank()) AutomationBlockType.CHECK_WIFI_SSID else AutomationBlockType.CHECK_NETWORK
        } else AutomationBlockType.OPAQUE_IMPORTED
        else -> AutomationBlockType.OPAQUE_IMPORTED
    }

    private fun actionBlock(type: String, c: Map<String, String>): AutomationBlockType = when (type) {
        "OPEN_APP" -> if (c["package_name"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.OPEN_APP
        "OPEN_URL" -> if (c["url"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.OPEN_URL
        "NOTIFICATION" -> AutomationBlockType.SHOW_NOTIFICATION
        "TOAST" -> if (c["message"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.SHOW_TOAST
        "DELAY" -> if (c["duration_value"]?.toLongOrNull() == null) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.WAIT
        "SET_VARIABLE" -> if (c["variable_name"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.SET_VARIABLE
        "BRIGHTNESS_ADJUST" -> if (c["level"]?.toIntOrNull()?.let { it in 0..100 } == true) AutomationBlockType.SET_SCREEN_BRIGHTNESS else AutomationBlockType.OPAQUE_IMPORTED
        "CALL_PHONE" -> if (c["number"].isNullOrBlank()) AutomationBlockType.OPAQUE_IMPORTED else AutomationBlockType.DIAL_NUMBER
        else -> AutomationBlockType.OPAQUE_IMPORTED
    }

    private fun normalizeActionConfig(type: String, raw: Map<String, String>): Map<String, String> = when (type) {
        "OPEN_APP" -> raw + ("packageName" to raw["package_name"].orEmpty())
        "CALL_PHONE" -> raw + ("phoneNumber" to raw["number"].orEmpty())
        "DELAY" -> {
            val value = raw["duration_value"]?.toLongOrNull() ?: 0L
            val millis = if (raw["duration_unit"] == "SEC") value * 1000L else value
            raw + ("durationMs" to millis.coerceIn(0L, 60_000L).toString())
        }
        "SET_VARIABLE" -> raw + ("name" to raw["variable_name"].orEmpty())
        "BRIGHTNESS_ADJUST" -> {
            val percent = raw["level"]?.toIntOrNull() ?: 0
            raw + ("brightness" to ((percent.coerceIn(0, 100) * 255) / 100).toString())
        }
        else -> raw
    }

    private fun JsonElement?.asText(): String? = (this as? JsonPrimitive)?.content
    private fun JsonElement.asConfigText(): String = if (this is JsonPrimitive) content else toString()
    private val BRANCH_TYPES = setOf(
        AutomationBlockType.CONDITION, AutomationBlockType.BRANCH, AutomationBlockType.CHECK_NETWORK,
        AutomationBlockType.CHECK_BATTERY, AutomationBlockType.CHECK_CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID, AutomationBlockType.CHECK_TIME_RANGE
    )
}
