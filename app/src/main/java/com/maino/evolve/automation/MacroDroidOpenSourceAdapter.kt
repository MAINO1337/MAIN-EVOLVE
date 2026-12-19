package com.maino.evolve.automation
import com.nexflow.core.flowschema.ImportWarning
import com.nexflow.core.macrodroid.MdrToFlowConverter
import com.nexflow.core.macrodroid.model.MdrMacro
import com.nexflow.core.macrodroid.parser.MdrParser
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64
/** Apache-2.0 NexFlow MacroDroid parser/converter integration. Unsupported items remain opaque. */
object MacroDroidOpenSourceAdapter {
    data class ImportedMacro(val flow: AutomationFlow, val warnings: List<ImportWarning>)
    fun looksLikeMacroDroid(raw: String): Boolean = MdrParser.looksLikeMacroDroid(raw)
    fun importDocument(raw: String, originalBytes: ByteArray): List<ImportedMacro> {
        val parsed = MdrParser.parse(raw).getOrThrow()
        require(parsed.macros.isNotEmpty()) { "MacroDroid export contains no readable macros." }
        val source = Base64.getEncoder().encodeToString(originalBytes)
        return parsed.macros.map { convert(it, source) }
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
            AutomationNode(
                id = "mdr-trigger-" + i + "-" + t.id,
                type = type,
                title = if (i == 0) "MacroDroid trigger: " + t.type else "Additional trigger (review required)",
                config = config(t.config, t.type, t.id) + if (i == 0) emptyMap() else mapOf(
                    "notExecutable" to "true",
                    "sourceWarning" to "EVOLVE currently accepts one entry trigger; MacroDroid trigger logic was OR."
                )
            )
        }
        nodes += triggers
        val conditions = source.conditions.map { c ->
            val type = conditionBlock(c.type, c.config)
            AutomationNode(
                id = "mdr-condition-" + c.id,
                type = type,
                title = if (type == AutomationBlockType.OPAQUE_IMPORTED) "Unsupported condition: " + c.type else "Condition: " + c.type,
                config = config(c.config, c.type, c.id) + if (c.negate) mapOf("negate" to "true") else emptyMap()
            )
        }
        nodes += conditions
        val actions = source.actions.sortedBy { it.order }.map { a ->
            val type = if (a.enabled) actionBlock(a.type) else AutomationBlockType.OPAQUE_IMPORTED
            AutomationNode(
                id = "mdr-action-" + a.id,
                type = type,
                title = if (type == AutomationBlockType.OPAQUE_IMPORTED) "Review unsupported action: " + a.type else "Action: " + a.type,
                config = config(a.config, a.type, a.id) + if (a.enabled) emptyMap() else mapOf(
                    "notExecutable" to "true", "sourceWarning" to "Source action was disabled."
                )
            )
        }
        nodes += actions
        val end = AutomationNode(id = "mdr-end-" + source.id, type = AutomationBlockType.END, title = "End")
        nodes += end
        val entry = triggers.firstOrNull() ?: AutomationNode(
            id = "mdr-trigger-fallback-" + source.id, type = AutomationBlockType.TRIGGER, title = "Manual trigger"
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
        actions.forEachIndexed { i, n -> edges += AutomationConnection(n.id, "NEXT", actions.getOrNull(i + 1)?.id ?: end.id) }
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
        "MANUAL" -> AutomationBlockType.TRIGGER
        else -> AutomationBlockType.TRIGGER
    }
    private fun conditionBlock(type: String, c: JsonObject): AutomationBlockType = when (type) {
        "CHARGING" -> AutomationBlockType.CHECK_CHARGING
        "BATTERY_LEVEL" -> if (c["direction"].asText() == "BELOW") AutomationBlockType.CHECK_BATTERY else AutomationBlockType.OPAQUE_IMPORTED
        "WIFI_CONNECTED" -> if (c["state"].asText() != "DISCONNECTED") {
            if (!c["ssid"].asText().isNullOrBlank()) AutomationBlockType.CHECK_WIFI_SSID else AutomationBlockType.CHECK_NETWORK
        } else AutomationBlockType.OPAQUE_IMPORTED
        else -> AutomationBlockType.OPAQUE_IMPORTED
    }
    private fun actionBlock(type: String): AutomationBlockType = when (type) {
        "OPEN_APP" -> AutomationBlockType.OPEN_APP
        "OPEN_URL" -> AutomationBlockType.OPEN_URL
        "NOTIFICATION" -> AutomationBlockType.SHOW_NOTIFICATION
        "TOAST" -> AutomationBlockType.SHOW_TOAST
        "DELAY" -> AutomationBlockType.WAIT
        "SET_VARIABLE" -> AutomationBlockType.SET_VARIABLE
        "HTTP_REQUEST" -> AutomationBlockType.HTTP_REQUEST
        "VOLUME_ADJUST" -> AutomationBlockType.SET_VOLUME
        "BRIGHTNESS_ADJUST" -> AutomationBlockType.SET_SCREEN_BRIGHTNESS
        "WIFI_TOGGLE" -> AutomationBlockType.SET_WIFI_STATE
        "BLUETOOTH_TOGGLE" -> AutomationBlockType.SET_BLUETOOTH_STATE
        "AIRPLANE_TOGGLE" -> AutomationBlockType.SET_AIRPLANE_MODE_STATE
        "CALL_PHONE" -> AutomationBlockType.DIAL_NUMBER
        else -> AutomationBlockType.OPAQUE_IMPORTED
    }
    private fun JsonElement?.asText(): String? = (this as? JsonPrimitive)?.content
    private fun JsonElement.asConfigText(): String = if (this is JsonPrimitive) content else toString()
    private val BRANCH_TYPES = setOf(
        AutomationBlockType.CONDITION, AutomationBlockType.BRANCH, AutomationBlockType.CHECK_NETWORK,
        AutomationBlockType.CHECK_BATTERY, AutomationBlockType.CHECK_CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID, AutomationBlockType.CHECK_TIME_RANGE
    )
}
