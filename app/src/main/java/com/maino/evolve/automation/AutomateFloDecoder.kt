package com.maino.evolve.automation

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * Independent, deliberately bounded reader for a verified subset of the
 * LlamaLab Automate .flo wire format. Unknown block types are rejected so
 * callers can preserve the original attachment instead of guessing fields.
 *
 * Verified block coverage includes FlowBeginning, AppKill, Delay, AppForeground,
 * App, Wi-Fi, Bluetooth, airplane-mode, battery and device-state decisions/actions,
 * plus VariableAssign, ToastShow and LogAppend and their expression wrappers.
 * This is not yet a claim of full .flo compatibility.
 */
object AutomateFloDecoder {
    private const val MAGIC = 0x4C41466C
    private const val MAX_BLOCKS = 250
    private const val MAX_OBJECTS = 2_000
    private const val MAX_STRING_BYTES = 1_000_000
    private const val MAX_DEPTH = 512

    fun decode(bytes: ByteArray, flowName: String = "Imported Automate flow"): AutomationFlow {
        require(bytes.size in 1..(5 * 1024 * 1024)) { ".flo file size is outside the supported 1–5 MB range." }
        val reader = Reader(bytes)
        val header = reader.readHeader()
        require(header.version == SUPPORTED_VERSION) { "Only Automate .flo version " + SUPPORTED_VERSION + " has a verified field layout." }
        require(header.topLevelObjectCount in 1..MAX_BLOCKS) {
            "This .flo flow exceeds the current 250-block import limit."
        }
        repeat(header.topLevelObjectCount) { reader.readObject(0) }
        require(reader.remaining() == 0) { "Unexpected trailing bytes after the .flo object table." }

        val blocks = reader.seen.filter { it.statementId != null }
        require(blocks.isNotEmpty()) { "The .flo file contains no supported statement blocks." }
        require(blocks.count { it.typeId == FLOW_BEGINNING } == 1) {
            "A decoded .flo flow must contain exactly one FlowBeginning block."
        }
        val statementIds = blocks.map { it.statementId!! }
        require(statementIds.distinct().size == statementIds.size) { "Duplicate Automate statement IDs were found." }

        val ids = blocks.associateWith { "flo-" + it.statementId.toString() }
        val nodes = blocks.map { block ->
            when (block.typeId) {
                FLOW_BEGINNING -> AutomationNode(
                    id = ids.getValue(block),
                    type = AutomationBlockType.TRIGGER,
                    title = block.title?.takeIf { it.isNotBlank() } ?: "Automate flow beginning",
                    config = mapOf("event" to "MANUAL", "sourceBlockTypeId" to FLOW_BEGINNING.toString())
                )
                ACTIVITY_START -> AutomationNode(
                    id = ids.getValue(block),
                    type = AutomationBlockType.OPEN_APP,
                    title = "Start app" + (block.packageName?.let { ": " + it } ?: ""),
                    config = mapOf(
                        "packageName" to block.packageName.orEmpty(),
                        "className" to block.className.orEmpty(),
                        "intentAction" to block.action.orEmpty(),
                        "dataUri" to block.uri.orEmpty(),
                        "mimeType" to block.mimeType.orEmpty(),
                        "categoriesExpression" to expressionText(block.categoriesExpression).orEmpty(),
                        "extrasExpression" to expressionText(block.extrasExpression).orEmpty(),
                        "flagsExpression" to expressionText(block.flagsExpression).orEmpty(),
                        "activityOptionsExpression" to expressionText(block.activityOptionsExpression).orEmpty(),
                        "chooserExpression" to expressionText(block.chooserExpression).orEmpty(),
                        "sourceBlockTypeId" to ACTIVITY_START.toString()
                    )
                )
                APP_KILL -> AutomationNode(
                    id = ids.getValue(block),
                    type = AutomationBlockType.APP_KILL,
                    title = "Stop app" + (block.packageName?.let { ": " + it } ?: ""),
                    config = mapOf(
                        "packageName" to block.packageName.orEmpty(),
                        "sourceBlockTypeId" to APP_KILL.toString()
                    )
                )
                APP_FOREGROUND -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "App foreground" + (block.packageName?.let { ": " + it } ?: ""),
                    config = mapOf("expression" to "appForeground", "packageName" to block.packageName.orEmpty(), "className" to block.className.orEmpty(), "sourceBlockTypeId" to APP_FOREGROUND.toString())
                )
                ARRAY_ADD -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.ARRAY_ADD,
                    title = "Add array element",
                    config = mapOf(
                        "arrayName" to block.arrayVariable?.stringValue.orEmpty(),
                        "index" to expressionText(block.indexExpression).orEmpty(),
                        "value" to expressionText(block.valueExpression).orEmpty(),
                        "sourceBlockTypeId" to ARRAY_ADD.toString()
                    )
                )
                ARRAY_REMOVE -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.ARRAY_REMOVE,
                    title = "Remove array element",
                    config = mapOf(
                        "arrayName" to block.arrayVariable?.stringValue.orEmpty(),
                        "index" to expressionText(block.indexExpression).orEmpty(),
                        "oldValueVariable" to block.oldValueVariable?.stringValue.orEmpty(),
                        "sourceBlockTypeId" to ARRAY_REMOVE.toString()
                    )
                )
                ARRAY_SET -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.ARRAY_SET,
                    title = "Set array element",
                    config = mapOf(
                        "arrayName" to block.arrayVariable?.stringValue.orEmpty(),
                        "index" to expressionText(block.indexExpression).orEmpty(),
                        "value" to expressionText(block.valueExpression).orEmpty(),
                        "sourceBlockTypeId" to ARRAY_SET.toString()
                    )
                )
                DICTIONARY_PUT -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.DICTIONARY_PUT,
                    title = "Put dictionary entry",
                    config = mapOf(
                        "dictionaryName" to block.dictionaryVariable?.stringValue.orEmpty(),
                        "key" to expressionText(block.keyExpression).orEmpty(),
                        "oldValueVariable" to block.oldValueVariable?.stringValue.orEmpty(),
                        "value" to expressionText(block.valueExpression).orEmpty(),
                        "valueType" to expressionText(block.valueTypeExpression).orEmpty(),
                        "sourceBlockTypeId" to DICTIONARY_PUT.toString()
                    )
                )
                DICTIONARY_REMOVE -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.DICTIONARY_REMOVE,
                    title = "Remove dictionary entry",
                    config = mapOf(
                        "dictionaryName" to block.dictionaryVariable?.stringValue.orEmpty(),
                        "key" to expressionText(block.keyExpression).orEmpty(),
                        "oldValueVariable" to block.oldValueVariable?.stringValue.orEmpty(),
                        "sourceBlockTypeId" to DICTIONARY_REMOVE.toString()
                    )
                )
                LABEL -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.LABEL,
                    title = "Label" + (block.expression?.stringValue?.takeIf { it.isNotBlank() }?.let { ": " + it } ?: ""),
                    config = mapOf("label" to block.expression?.stringValue.orEmpty(), "sourceBlockTypeId" to LABEL.toString())
                )
                EXPRESSION_DECISION -> {
                    val expression = block.expression
                    val raw = when (expression?.typeId) {
                        STRING_EXPR, VARIABLE_EXPR -> expression.stringValue.orEmpty()
                        DOUBLE_EXPR -> expression.doubleValue?.toString().orEmpty()
                        BOOLEAN_OBJECT -> expression.booleanValue?.toString().orEmpty()
                        else -> ""
                    }
                    AutomationNode(
                        id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                        title = "Expression decision",
                        config = mapOf(
                            "expression" to raw,
                            "expressionTypeId" to (expression?.typeId ?: 0).toString(),
                            "sourceBlockTypeId" to EXPRESSION_DECISION.toString()
                        )
                    )
                }
                CAR_MODE_ENABLED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Car mode enabled?",
                    config = mapOf("expression" to "carModeEnabled", "sourceBlockTypeId" to CAR_MODE_ENABLED.toString())
                )
                WIFI_ENABLED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Wi-Fi enabled?",
                    config = mapOf("expression" to "wifiEnabled", "sourceBlockTypeId" to WIFI_ENABLED.toString())
                )
                APP_INSTALLED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "App installed" + (block.packageName?.let { ": " + it } ?: ""),
                    config = mapOf("expression" to "appInstalled", "packageName" to block.packageName.orEmpty(), "sourceBlockTypeId" to APP_INSTALLED.toString())
                )
                BATTERY_CHARGING -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Battery charging?",
                    config = mapOf("expression" to "batteryCharging", "sourceBlockTypeId" to BATTERY_CHARGING.toString())
                )
                DEVICE_DOCKED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Device docked?",
                    config = mapOf("expression" to "deviceDocked", "modes" to (block.modes ?: 0.0).toString(), "sourceBlockTypeId" to DEVICE_DOCKED.toString())
                )
                SCREEN_BRIGHTNESS -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Screen brightness",
                    config = mapOf("expression" to "screenBrightness", "minLevel" to (block.minLevel ?: 0.0).toString(), "maxLevel" to (block.maxLevel ?: 100.0).toString(), "sourceBlockTypeId" to SCREEN_BRIGHTNESS.toString())
                )
                BATTERY_LEVEL -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Battery level",
                    config = mapOf("expression" to "batteryLevel", "minLevel" to (block.minLevel ?: 0.0).toString(), "maxLevel" to (block.maxLevel ?: 100.0).toString(), "sourceBlockTypeId" to BATTERY_LEVEL.toString())
                )
                BLUETOOTH_ENABLED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Bluetooth enabled?",
                    config = mapOf("expression" to "bluetoothEnabled", "sourceBlockTypeId" to BLUETOOTH_ENABLED.toString())
                )
                AIRPLANE_MODE_ENABLED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Airplane mode enabled?",
                    config = mapOf("expression" to "airplaneModeEnabled", "sourceBlockTypeId" to AIRPLANE_MODE_ENABLED.toString())
                )
                BLUETOOTH_SET_STATE -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.SET_BLUETOOTH_STATE,
                    title = "Set Bluetooth state",
                    config = mapOf("enabled" to block.enabled.toString(), "sourceBlockTypeId" to BLUETOOTH_SET_STATE.toString())
                )
                AIRPLANE_MODE_SET_STATE -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.SET_AIRPLANE_MODE_STATE,
                    title = "Set airplane mode state",
                    config = mapOf("enabled" to block.enabled.toString(), "sourceBlockTypeId" to AIRPLANE_MODE_SET_STATE.toString())
                )
                WIFI_NETWORK_CONNECTED -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.CONDITION,
                    title = "Wi-Fi network connected" + (block.ssid?.let { ": " + it } ?: ""),
                    config = mapOf("expression" to "wifiConnected", "ssid" to block.ssid.orEmpty(), "sourceBlockTypeId" to WIFI_NETWORK_CONNECTED.toString())
                )
                VARIABLE_ASSIGN -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.SET_VARIABLE,
                    title = "Assign variable: " + block.variableName.orEmpty(),
                    config = mapOf("name" to block.variableName.orEmpty(), "value" to block.value.orEmpty(), "sourceBlockTypeId" to VARIABLE_ASSIGN.toString())
                )
                WIFI_SET_STATE -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.SET_WIFI_STATE,
                    title = "Set Wi-Fi state",
                    config = mapOf("enabled" to block.enabled.toString(), "sourceBlockTypeId" to WIFI_SET_STATE.toString())
                )
                TOAST_SHOW -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.SHOW_TOAST,
                    title = "Show toast",
                    config = mapOf("message" to block.message.orEmpty(), "sourceBlockTypeId" to TOAST_SHOW.toString())
                )
                LOG_APPEND -> AutomationNode(
                    id = ids.getValue(block), type = AutomationBlockType.LOG_EVENT,
                    title = "Append to log",
                    config = mapOf("message" to block.message.orEmpty(), "sourceBlockTypeId" to LOG_APPEND.toString())
                )
                DELAY -> {
                    val millis = ((block.seconds ?: error("Delay block has no decoded duration.")) * 1_000.0)
                    require(millis.isFinite() && millis in 0.0..86_400_000.0) {
                        "Delay duration is outside the supported 0–24 hour range."
                    }
                    AutomationNode(
                        id = ids.getValue(block),
                        type = AutomationBlockType.WAIT,
                        title = "Delay " + (block.seconds ?: 0.0) + " seconds",
                        config = mapOf(
                            "durationMs" to millis.toLong().toString(),
                            "sourceBlockTypeId" to DELAY.toString()
                        )
                    )
                }
                else -> error("Unsupported Automate statement block type ID " + block.typeId + ".")
            }
        }
        val connections = mutableListOf<AutomationConnection>()
        val syntheticEnds = mutableListOf<AutomationNode>()
        blocks.forEach { block ->
            val from = ids[block] ?: error("Source block was not indexed.")
            if (block.typeId in DECISION_TYPES) {
                val positive = block.positive
                if (positive != null) connections += AutomationConnection(from, "YES", ids[positive] ?: error("Positive branch targets an unsupported block."))
                else {
                    val end = AutomationNode(type = AutomationBlockType.END, title = "End (positive branch)")
                    syntheticEnds += end
                    connections += AutomationConnection(from, "YES", end.id)
                }
                val negative = block.negative
                if (negative != null) connections += AutomationConnection(from, "NO", ids[negative] ?: error("Negative branch targets an unsupported block."))
                else {
                    val end = AutomationNode(type = AutomationBlockType.END, title = "End (negative branch)")
                    syntheticEnds += end
                    connections += AutomationConnection(from, "NO", end.id)
                }
            } else {
                val next = block.next
                if (next != null) connections += AutomationConnection(from, "NEXT", ids[next] ?: error("A statement connection targets an unsupported block."))
                else {
                    val end = AutomationNode(type = AutomationBlockType.END, title = "End (imported flow)")
                    syntheticEnds += end
                    connections += AutomationConnection(from, "NEXT", end.id)
                }
            }
        }
        return AutomationFlow(
            name = flowName.ifBlank { "Imported Automate flow" }.take(80),
            nodes = nodes + syntheticEnds,
            connections = connections,
            sourceFormat = "LLAMALAB_FLO_PARTIAL",
            sourceVersion = header.version.toString(),
            sourcePayloadBase64 = Base64.getEncoder().encodeToString(bytes)
        )
    }

    private class FloObject(val typeId: Int) {
        var statementId: Long? = null
        var cellX: Long? = null
        var cellY: Long? = null
        var next: FloObject? = null
        var positive: FloObject? = null
        var negative: FloObject? = null
        var title: String? = null
        var packageName: String? = null
        var className: String? = null
        var action: String? = null
        var uri: String? = null
        var mimeType: String? = null
        var ssid: String? = null
        var variableName: String? = null
        var value: String? = null
        var enabled: Boolean? = null
        var minLevel: Double? = null
        var maxLevel: Double? = null
        var modes: Double? = null
        var message: String? = null
        var seconds: Double? = null
        var stringValue: String? = null
        var doubleValue: Double? = null
        var booleanValue: Boolean? = null
        var expression: FloObject? = null
        var categoriesExpression: FloObject? = null
        var extrasExpression: FloObject? = null
        var flagsExpression: FloObject? = null
        var activityOptionsExpression: FloObject? = null
        var chooserExpression: FloObject? = null
        var indexExpression: FloObject? = null
        var arrayVariable: FloObject? = null
        var dictionaryVariable: FloObject? = null
        var keyExpression: FloObject? = null
        var oldValueVariable: FloObject? = null
        var valueExpression: FloObject? = null
        var valueTypeExpression: FloObject? = null
    }

    private class Reader(bytes: ByteArray) {
        private val input = DataInputStream(ByteArrayInputStream(bytes))
        val seen = mutableListOf<FloObject>()

        fun remaining(): Int = input.available()

        fun readHeader(): AutomateFloHeader {
            require(input.readInt() == MAGIC) { "Invalid Automate .flo signature." }
            val version = input.readUnsignedShort()
            val nextId = readSignedVarInt()
            val count = readUnsignedVarInt()
            require(count in 1L..MAX_BLOCKS.toLong()) { "Invalid Automate top-level block count." }
            return AutomateFloHeader(version, nextId, count.toInt())
        }

        fun readObject(depth: Int): FloObject? {
            require(depth <= MAX_DEPTH) { "Automate object nesting exceeds the safety limit." }
            val encodedType = readSignedVarInt()
            if (encodedType == 0L) return null
            if (encodedType < 0L) {
                require(encodedType != Long.MIN_VALUE) { "Invalid Automate object back-reference." }
                val index = (-encodedType - 1L).toInt()
                return seen.getOrNull(index)
                    ?: throw IllegalArgumentException("Invalid Automate object back-reference index " + index + ".")
            }
            require(encodedType <= Int.MAX_VALUE.toLong()) { "Automate block type ID is out of range." }
            require(seen.size < MAX_OBJECTS) { "Automate object table exceeds the safety limit." }
            val obj = FloObject(encodedType.toInt())
            seen += obj
            when (obj.typeId) {
                FLOW_BEGINNING -> {
                    readStatementHeader(obj)
                    obj.next = readObject(depth + 1)
                    obj.title = readModifiedUtf()
                    obj.booleanValue = readBooleanByte()
                    readBooleanByte() // parallel
                    readObject(depth + 1) // optional variable payload
                    readObject(depth + 1) // optional fiber URI
                }
                LABEL -> {
                    readActionHeader(obj, depth)
                    obj.expression = readObject(depth + 1)
                }
                EXPRESSION_DECISION -> {
                    readStatementHeader(obj)
                    obj.positive = readObject(depth + 1)
                    obj.negative = readObject(depth + 1)
                    obj.expression = readObject(depth + 1)
                }
                ARRAY_ADD, ARRAY_SET -> {
                    readActionHeader(obj, depth)
                    obj.indexExpression = readObject(depth + 1)
                    obj.arrayVariable = readObject(depth + 1)
                    obj.valueExpression = readObject(depth + 1)
                    require(!obj.arrayVariable?.stringValue.isNullOrBlank()) { "Array action has no array variable." }
                }
                ARRAY_REMOVE -> {
                    readActionHeader(obj, depth)
                    obj.indexExpression = readObject(depth + 1)
                    obj.arrayVariable = readObject(depth + 1)
                    obj.oldValueVariable = readObject(depth + 1)
                    require(!obj.arrayVariable?.stringValue.isNullOrBlank()) { "Array remove has no array variable." }
                }
                DICTIONARY_PUT -> {
                    readActionHeader(obj, depth)
                    obj.keyExpression = readObject(depth + 1)
                    obj.dictionaryVariable = readObject(depth + 1)
                    obj.oldValueVariable = readObject(depth + 1)
                    obj.valueExpression = readObject(depth + 1)
                    obj.valueTypeExpression = readObject(depth + 1)
                    require(!obj.dictionaryVariable?.stringValue.isNullOrBlank()) { "Dictionary put has no dictionary variable." }
                }
                DICTIONARY_REMOVE -> {
                    readActionHeader(obj, depth)
                    obj.keyExpression = readObject(depth + 1)
                    obj.dictionaryVariable = readObject(depth + 1)
                    obj.oldValueVariable = readObject(depth + 1)
                    require(!obj.dictionaryVariable?.stringValue.isNullOrBlank()) { "Dictionary remove has no dictionary variable." }
                }
                APP_KILL -> {
                    readActionHeader(obj)
                    obj.packageName = readObject(depth + 1)?.stringValue
                    require(!obj.packageName.isNullOrBlank()) { "Automate Stop app block has no package name." }
                }
                ACTIVITY_START -> {
                    readActionHeader(obj, depth)
                    obj.packageName = readObject(depth + 1)?.stringValue
                    obj.className = readObject(depth + 1)?.stringValue
                    obj.action = readObject(depth + 1)?.stringValue
                    obj.uri = readObject(depth + 1)?.stringValue
                    obj.mimeType = readObject(depth + 1)?.stringValue
                    obj.categoriesExpression = readObject(depth + 1)
                    obj.extrasExpression = readObject(depth + 1)
                    obj.flagsExpression = readObject(depth + 1)
                    obj.activityOptionsExpression = readObject(depth + 1)
                    obj.chooserExpression = readObject(depth + 1)
                    require(!obj.packageName.isNullOrBlank()) { "Automate App start block has no package name." }
                }
                APP_FOREGROUND -> {
                    readDecisionHeader(obj, depth)
                    obj.packageName = readObject(depth + 1)?.stringValue
                    obj.className = readObject(depth + 1)?.stringValue
                    readObject(depth + 1) // optional package-name variable
                    readObject(depth + 1) // optional class-name variable
                }
                WIFI_ENABLED, BLUETOOTH_ENABLED, AIRPLANE_MODE_ENABLED, CAR_MODE_ENABLED -> readDecisionHeader(obj, depth)
                APP_INSTALLED -> {
                    readDecisionHeader(obj, depth)
                    obj.packageName = readObject(depth + 1)?.stringValue
                    repeat(8) { readObject(depth + 1) } // optional app metadata variables
                }
                BATTERY_CHARGING -> {
                    readDecisionHeader(obj, depth)
                    readObject(depth + 1) // optional time-until-fully-charged variable
                }
                DEVICE_DOCKED -> {
                    readDecisionHeader(obj, depth)
                    obj.modes = readObject(depth + 1)?.doubleValue
                }
                SCREEN_BRIGHTNESS -> {
                    readDecisionHeader(obj, depth)
                    obj.minLevel = readObject(depth + 1)?.doubleValue
                    obj.maxLevel = readObject(depth + 1)?.doubleValue
                    readObject(depth + 1) // optional brightness variable
                    readObject(depth + 1) // scale
                    readObject(depth + 1) // automatic mode
                    readObject(depth + 1) // automatic-mode variable
                    readObject(depth + 1) // adjustment variable
                }
                BATTERY_LEVEL -> {
                    readDecisionHeader(obj, depth)
                    obj.minLevel = readObject(depth + 1)?.doubleValue
                    obj.maxLevel = readObject(depth + 1)?.doubleValue
                    readObject(depth + 1) // optional level variable
                }
                BLUETOOTH_SET_STATE, AIRPLANE_MODE_SET_STATE -> {
                    readActionHeader(obj, depth)
                    obj.enabled = readObject(depth + 1)?.booleanValue
                    require(obj.enabled != null) { "Automate radio-state block has an unsupported state expression." }
                }
                WIFI_NETWORK_CONNECTED -> {
                    readDecisionHeader(obj, depth)
                    obj.ssid = readObject(depth + 1)?.stringValue
                    readObject(depth + 1) // BSSID filter
                    repeat(6) { readObject(depth + 1) } // optional connected-network variables
                }
                VARIABLE_ASSIGN -> {
                    readActionHeader(obj, depth)
                    obj.value = readObject(depth + 1)?.stringValue
                    obj.variableName = readObject(depth + 1)?.stringValue
                    require(!obj.variableName.isNullOrBlank()) { "Automate variable assignment has no variable name." }
                }
                WIFI_SET_STATE -> {
                    readActionHeader(obj, depth)
                    obj.enabled = readObject(depth + 1)?.booleanValue
                    require(obj.enabled != null) { "Automate Wi-Fi state block has an unsupported state expression." }
                }
                TOAST_SHOW -> {
                    readIntermittentActionHeader(obj, depth)
                    obj.message = readObject(depth + 1)?.stringValue
                    readObject(depth + 1) // optional toast duration
                    require(obj.message != null) { "Automate toast block has no message expression." }
                }
                LOG_APPEND -> {
                    readActionHeader(obj, depth)
                    obj.message = readObject(depth + 1)?.stringValue
                    readObject(depth + 1) // optional log timestamp expression
                    require(obj.message != null) { "Automate log block has no message expression." }
                }
                DELAY -> {
                    readIntermittentActionHeader(obj, depth)
                    readObject(depth + 1) // optional wakeup boolean
                    obj.seconds = readObject(depth + 1)?.doubleValue
                    require(obj.seconds != null) { "Automate Delay block has an unsupported duration expression." }
                }
                STRING_EXPR, VARIABLE_EXPR -> obj.stringValue = readModifiedUtf()
                DOUBLE_EXPR -> obj.doubleValue = readDouble()
                BOOLEAN_OBJECT -> obj.booleanValue = readBooleanByte()
                else -> throw IllegalArgumentException(
                    "Unsupported Automate block/object type ID " + obj.typeId +
                        "; its binary field layout is not assumed."
                )
            }
            return obj
        }

        private fun readStatementHeader(obj: FloObject) {
            obj.statementId = readSignedVarInt()
            obj.cellX = readSignedVarInt()
            obj.cellY = readSignedVarInt()
        }

        private fun readActionHeader(obj: FloObject, depth: Int = 0) {
            readStatementHeader(obj)
            obj.next = readObject(depth + 1)
        }

        private fun readIntermittentActionHeader(obj: FloObject, depth: Int) {
            readActionHeader(obj, depth)
            readObject(depth + 1) // continuity
        }

        private fun readDecisionHeader(obj: FloObject, depth: Int) {
            readStatementHeader(obj)
            obj.positive = readObject(depth + 1)
            obj.negative = readObject(depth + 1)
            readObject(depth + 1) // continuity
        }

        private fun readBooleanByte(): Boolean {
            val value = input.readUnsignedByte()
            require(value == 0 || value == 1) { "Invalid Automate boolean value." }
            return value == 1
        }

        private fun readDouble(): Double =
            ByteBuffer.wrap(readBytes(8)).order(ByteOrder.BIG_ENDIAN).double

        private fun readModifiedUtf(): String {
            val length = readUnsignedVarInt()
            require(length <= MAX_STRING_BYTES.toLong() && length <= input.available().toLong()) {
                "Automate string length is invalid or exceeds the file boundary."
            }
            val bytes = readBytes(length.toInt())
            val chars = CharArray(bytes.size)
            var source = 0
            var target = 0
            while (source < bytes.size) {
                val first = bytes[source].toInt() and 0xFF
                when {
                    first in 0x01..0x7F -> {
                        chars[target++] = first.toChar()
                        source++
                    }
                    first and 0xE0 == 0xC0 -> {
                        require(source + 1 < bytes.size) { "Truncated modified UTF-8 sequence." }
                        val second = bytes[source + 1].toInt() and 0xFF
                        require(second and 0xC0 == 0x80) { "Invalid modified UTF-8 continuation byte." }
                        chars[target++] = (((first and 0x1F) shl 6) or (second and 0x3F)).toChar()
                        source += 2
                    }
                    first and 0xF0 == 0xE0 -> {
                        require(source + 2 < bytes.size) { "Truncated modified UTF-8 sequence." }
                        val second = bytes[source + 1].toInt() and 0xFF
                        val third = bytes[source + 2].toInt() and 0xFF
                        require(second and 0xC0 == 0x80 && third and 0xC0 == 0x80) {
                            "Invalid modified UTF-8 continuation byte."
                        }
                        chars[target++] = (((first and 0x0F) shl 12) or
                            ((second and 0x3F) shl 6) or (third and 0x3F)).toChar()
                        source += 3
                    }
                    else -> throw IllegalArgumentException("Invalid modified UTF-8 leading byte.")
                }
            }
            return String(chars, 0, target)
        }

        private fun readBytes(count: Int): ByteArray {
            require(count >= 0 && count <= input.available()) { "Truncated Automate .flo payload." }
            return ByteArray(count).also { input.readFully(it) }
        }

        private fun readSignedVarInt(): Long {
            val value = readUnsignedVarInt()
            return (value ushr 1) xor -(value and 1L)
        }

        private fun readUnsignedVarInt(): Long {
            var result = 0L
            var shift = 0
            repeat(10) { index ->
                val value = input.readUnsignedByte()
                if (index == 9) require(value and 0xFE == 0) {
                    "Automate variable-length integer exceeds 64 bits."
                }
                result = result or ((value and 0x7F).toLong() shl shift)
                if (value and 0x80 == 0) return result
                shift += 7
            }
            throw IllegalArgumentException("Malformed Automate variable-length integer.")
        }
    }

    private const val FLOW_BEGINNING = 1072
    private const val APP_KILL = 1221
    private const val ARRAY_ADD = 1009
    private const val ARRAY_REMOVE = 1010
    private const val ARRAY_SET = 1011
    private const val DICTIONARY_PUT = 1055
    private const val DICTIONARY_REMOVE = 1056
    private const val CAR_MODE_ENABLED = 1201
    private const val EXPRESSION_DECISION = 1058
    private const val LABEL = 1288
    private const val ACTIVITY_START = 1001
    private const val DELAY = 1046
    private const val APP_FOREGROUND = 1006
    private const val WIFI_NETWORK_CONNECTED = 1146
    private const val WIFI_ENABLED = 1147
    private const val WIFI_SET_STATE = 1149
    private const val BATTERY_LEVEL = 1021
    private const val APP_INSTALLED = 1007
    private const val BATTERY_CHARGING = 1369
    private const val DEVICE_DOCKED = 1047
    private const val SCREEN_BRIGHTNESS = 1113
    private const val BLUETOOTH_ENABLED = 1155
    private const val AIRPLANE_MODE_ENABLED = 1003
    private const val BLUETOOTH_SET_STATE = 1156
    private const val AIRPLANE_MODE_SET_STATE = 1165
    private const val SUPPORTED_VERSION = 114
    private const val VARIABLE_ASSIGN = 1012
    private const val TOAST_SHOW = 1120
    private const val LOG_APPEND = 1093
    private fun expressionText(value: FloObject?): String? = when (value?.typeId) {
        STRING_EXPR, VARIABLE_EXPR -> value.stringValue
        DOUBLE_EXPR -> value.doubleValue?.toString()
        BOOLEAN_OBJECT -> value.booleanValue?.let { if (it) "1" else "0" }
        else -> null
    }
    private val DECISION_TYPES = setOf(APP_FOREGROUND, WIFI_ENABLED, WIFI_NETWORK_CONNECTED, BATTERY_LEVEL, APP_INSTALLED, BATTERY_CHARGING, DEVICE_DOCKED, SCREEN_BRIGHTNESS, BLUETOOTH_ENABLED, AIRPLANE_MODE_ENABLED, CAR_MODE_ENABLED, EXPRESSION_DECISION)
    private const val STRING_EXPR = 106
    private const val VARIABLE_EXPR = 102
    private const val DOUBLE_EXPR = 104
    private const val BOOLEAN_OBJECT = 1
}
