package com.maino.evolve.automation

import com.maino.evolve.engine.AutomateExpressionEvaluator

data class VirtualDeviceState(
    val networkAvailable: Boolean = true,
    val batteryPercent: Int = 75,
    val charging: Boolean = false,
    val wifiSsid: String = "",
    val variables: Map<String, String> = emptyMap(),
    val simulatedLogEntries: Int = 0,
    val arrays: Map<String, List<String>> = emptyMap(),
    val dictionaries: Map<String, Map<String, String>> = emptyMap()
)

data class AutomationSimulationResult(
    val completed: Boolean,
    val trace: List<String>,
    val finalState: VirtualDeviceState,
    val blockedReason: String? = null
)

private data class SimulationForEachEntry(val value: Any?, val index: Int, val key: String? = null)
private data class SimulationForEachState(
    val entries: List<SimulationForEachEntry>,
    var nextIndex: Int = 0,
    var currentAssigned: Boolean = false
)

/** Runs supported flow logic against in-memory state. No Android services or external actions are invoked. */
class AutomationFlowSimulator(
    private val validator: AutomationFlowValidator = AutomationFlowValidator(),
    private val maxSteps: Int = 500
) {
    fun run(
        flow: AutomationFlow,
        trigger: String,
        initialState: VirtualDeviceState = VirtualDeviceState()
    ): AutomationSimulationResult {
        val validation = validator.validate(flow)
        if (!validation.valid) {
            return AutomationSimulationResult(
                false, listOf("BLOCKED: " + validation.issues.joinToString { it.message }),
                initialState, "Flow validation failed."
            )
        }

        val byId = flow.nodes.associateBy { it.id }
        val start = flow.nodes.firstOrNull { it.type.family == "TRIGGER" }
            ?: return AutomationSimulationResult(false, listOf("BLOCKED: no trigger"), initialState, "No trigger.")
        val expected = start.config["event"] ?: start.config["filter"] ?: start.type.name
        if (trigger != expected && trigger != start.type.name && !(start.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")) {
            return AutomationSimulationResult(
                false, listOf("TRIGGER MISMATCH: expected " + expected + ", received " + trigger),
                initialState, "Trigger did not match."
            )
        }

        var state = initialState
        var currentId = flow.connections.firstOrNull { it.fromNodeId == start.id && it.fromPort == "NEXT" }?.toNodeId
        val trace = mutableListOf("TRIGGER MATCH: " + trigger)
        val visits = mutableMapOf<String, Int>()
        val forEachStates = mutableMapOf<String, SimulationForEachState>()
        var steps = 0

        while (currentId != null && steps++ < maxSteps) {
            val node = byId[currentId]
                ?: return AutomationSimulationResult(false, trace, state, "Connection points to a missing block.")
            val visitCount = (visits[node.id] ?: 0) + 1
            visits[node.id] = visitCount
            if (visitCount > maxSteps) {
                return AutomationSimulationResult(false, trace + "BLOCKED: iteration safety limit reached.", state, "Iteration safety limit reached.")
            }

            when (node.type) {
                AutomationBlockType.END -> {
                    trace += "FLOW END"
                    return AutomationSimulationResult(true, trace, state)
                }
                AutomationBlockType.CHECK_NETWORK -> {
                    val passed = state.networkAvailable
                    trace += "CHECK_NETWORK=" + passed
                    currentId = edge(flow, node.id, if (hasPort(flow, node.id, "YES") || hasPort(flow, node.id, "NO")) if (passed) "YES" else "NO" else "NEXT")
                }
                AutomationBlockType.CHECK_BATTERY -> {
                    val threshold = node.config["thresholdPercent"]?.toIntOrNull() ?: 20
                    val passed = state.batteryPercent <= threshold
                    trace += "CHECK_BATTERY=" + passed
                    currentId = edge(flow, node.id, if (hasPort(flow, node.id, "YES") || hasPort(flow, node.id, "NO")) if (passed) "YES" else "NO" else "NEXT")
                }
                AutomationBlockType.CHECK_CHARGING -> {
                    trace += "CHECK_CHARGING=" + state.charging
                    currentId = edge(flow, node.id, if (hasPort(flow, node.id, "YES") || hasPort(flow, node.id, "NO")) if (state.charging) "YES" else "NO" else "NEXT")
                }
                AutomationBlockType.CHECK_WIFI_SSID -> {
                    val passed = state.wifiSsid == node.config["ssid"].orEmpty()
                    trace += "CHECK_WIFI_SSID=" + passed
                    currentId = edge(flow, node.id, if (hasPort(flow, node.id, "YES") || hasPort(flow, node.id, "NO")) if (passed) "YES" else "NO" else "NEXT")
                }
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val passed = state.variables["timeRange"] == node.config["time"]
                    trace += "CHECK_TIME_RANGE=" + passed
                    currentId = edge(flow, node.id, if (hasPort(flow, node.id, "YES") || hasPort(flow, node.id, "NO")) if (passed) "YES" else "NO" else "NEXT")
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> {
                    val expression = node.config["expression"].orEmpty()
                    val passed = when (expression) {
                        "appForeground" -> {
                            val expected = node.config["packageName"].orEmpty()
                            val actual = state.variables["foregroundPackage"].orEmpty()
                            actual.isNotBlank() && (expected.isBlank() || actual == expected)
                        }
                        "wifiEnabled" -> state.variables["wifiEnabled"] == "true"
                        "wifiConnected" -> {
                            val expected = node.config["ssid"].orEmpty()
                            state.wifiSsid.isNotBlank() && (expected.isBlank() || state.wifiSsid == expected)
                        }
                        "bluetoothEnabled" -> state.variables["bluetoothEnabled"] == "true"
                        "airplaneModeEnabled" -> state.variables["airplaneModeEnabled"] == "true"
                        "batteryLevel" -> {
                            val minimum = node.config["minLevel"]?.toDoubleOrNull() ?: 0.0
                            val maximum = node.config["maxLevel"]?.toDoubleOrNull() ?: 100.0
                            state.batteryPercent.toDouble() in minimum..maximum
                        }
                        "batteryCharging" -> state.charging
                        "deviceDocked" -> state.variables["deviceDocked"] == "true"
                        "appInstalled" -> {
                            val expected = node.config["packageName"].orEmpty()
                            val installed = state.variables["installedPackages"].orEmpty().split(",").map { it.trim() }
                            if (expected.isBlank()) state.variables["appInstalled"] == "true" else expected in installed
                        }
                        "screenBrightness" -> {
                            val actual = state.variables["screenBrightness"]?.toDoubleOrNull() ?: -1.0
                            val minimum = node.config["minLevel"]?.toDoubleOrNull() ?: 0.0
                            val maximum = node.config["maxLevel"]?.toDoubleOrNull() ?: 100.0
                            actual in minimum..maximum
                        }
                        else -> state.variables[expression] == "true" || expression.equals("true", true)
                    }
                    trace += "BRANCH " + expression + " => " + passed
                    currentId = edge(flow, node.id, if (passed) "YES" else "NO")
                }
                AutomationBlockType.FOR_EACH -> {
                    val iteration = try {
                        forEachStates.getOrPut(node.id) { createForEachState(node, state) }
                    } catch (error: Exception) {
                        val reason = "For Each container is invalid: " + (error.message ?: "unsupported container")
                        return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                    }
                    val until = node.config["until"].orEmpty()
                    val stop = if (iteration.currentAssigned && until.isNotBlank()) {
                        try {
                            AutomateExpressionEvaluator.truthy(
                                AutomateExpressionEvaluator.evaluate(until, expressionVariables(state))
                            )
                        } catch (error: Exception) {
                            val reason = "For Each Until expression is invalid: " + (error.message ?: "unsupported expression")
                            return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                        }
                    } else false
                    if (stop || iteration.nextIndex >= iteration.entries.size) {
                        forEachStates.remove(node.id)
                        trace += if (stop) "SIMULATED FOR EACH STOPPED BY UNTIL" else "SIMULATED FOR EACH COMPLETE"
                        currentId = edge(flow, node.id, "OK")
                        if (currentId == null) {
                            trace += "FLOW END"
                            return AutomationSimulationResult(true, trace, state)
                        }
                    } else {
                        val entry = iteration.entries[iteration.nextIndex++]
                        iteration.currentAssigned = true
                        node.config["valueVariable"]?.takeIf { it.isNotBlank() }?.let { name ->
                            state = state.copy(variables = putVariable(state.variables, name,
                                AutomateExpressionEvaluator.toExpressionSource(entry.value)))
                        }
                        node.config["indexVariable"]?.takeIf { it.isNotBlank() }?.let { name ->
                            state = state.copy(variables = putVariable(state.variables, name, entry.index.toString() + ".0"))
                        }
                        node.config["keyVariable"]?.takeIf { it.isNotBlank() }?.let { name ->
                            state = state.copy(variables = putVariable(state.variables, name,
                                AutomateExpressionEvaluator.toExpressionSource(entry.key)))
                        }
                        trace += "SIMULATED FOR EACH ENTRY " + entry.index
                        currentId = edge(flow, node.id, "DO")
                    }
                }
                AutomationBlockType.LOOP -> {
                    val limit = (node.config["maxIterations"]?.toIntOrNull() ?: 1).coerceIn(1, 100)
                    trace += "LOOP iteration " + visitCount + " / " + limit
                    currentId = if (visitCount <= limit) edge(flow, node.id, "NEXT") else edge(flow, node.id, "ERROR")
                }
                AutomationBlockType.WAIT, AutomationBlockType.DELAY_UNTIL -> {
                    trace += "SIMULATED WAIT: " + (node.config["durationMs"] ?: "until condition")
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val name = node.config["name"].orEmpty()
                    if (name.isBlank()) return AutomationSimulationResult(false, trace, state, "Variable name is missing.")
                    state = state.copy(variables = state.variables + (name to node.config["value"].orEmpty()))
                    trace += "SIMULATED VARIABLE: " + name + " updated"
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.ARRAY_ADD -> {
                    val name = node.config["arrayName"].orEmpty()
                    if (name.isBlank()) return AutomationSimulationResult(false, trace, state, "Array name is missing.")
                    val values = state.arrays[name].orEmpty().toMutableList()
                    val rawIndex = node.config["index"].orEmpty()
                    val index = rawIndex.toIntOrNull()
                    val value = resolveValue(node.config["value"].orEmpty(), state)
                    if (index == null || index < 0 || index > values.size) values.add(value) else values.add(index, value)
                    state = state.copy(arrays = state.arrays + (name to values.toList()))
                    trace += "SIMULATED ARRAY ADD: " + name + " size=" + values.size
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.ARRAY_REMOVE -> {
                    val name = node.config["arrayName"].orEmpty()
                    val index = resolveValue(node.config["index"].orEmpty(), state).toIntOrNull()
                    val values = state.arrays[name].orEmpty().toMutableList()
                    if (name.isBlank() || index == null || index !in values.indices) {
                        return AutomationSimulationResult(false, trace, state, "Array remove requires a valid array name and index.")
                    }
                    val removed = values.removeAt(index)
                    val oldValueVariable = node.config["oldValueVariable"].orEmpty()
                    val variables = if (oldValueVariable.isBlank()) state.variables else state.variables + (oldValueVariable to removed)
                    state = state.copy(arrays = state.arrays + (name to values.toList()), variables = variables)
                    trace += "SIMULATED ARRAY REMOVE: " + name + "[" + index + "]"
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.ARRAY_SET -> {
                    val name = node.config["arrayName"].orEmpty()
                    val index = resolveValue(node.config["index"].orEmpty(), state).toIntOrNull()
                    val values = state.arrays[name].orEmpty().toMutableList()
                    if (name.isBlank() || index == null || index !in values.indices) {
                        return AutomationSimulationResult(false, trace, state, "Array set requires a valid array name and existing index.")
                    }
                    values[index] = resolveValue(node.config["value"].orEmpty(), state)
                    state = state.copy(arrays = state.arrays + (name to values.toList()))
                    trace += "SIMULATED ARRAY SET: " + name + "[" + index + "]"
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.DICTIONARY_PUT -> {
                    val name = node.config["dictionaryName"].orEmpty()
                    val key = resolveValue(node.config["key"].orEmpty(), state)
                    if (name.isBlank() || key.isBlank()) return AutomationSimulationResult(false, trace, state, "Dictionary name or key is missing.")
                    val entries = state.dictionaries[name].orEmpty()
                    val oldValue = entries[key]
                    val oldValueVariable = node.config["oldValueVariable"].orEmpty()
                    val variables = if (oldValueVariable.isBlank() || oldValue == null) state.variables
                        else state.variables + (oldValueVariable to oldValue)
                    val updated = entries + (key to resolveValue(node.config["value"].orEmpty(), state))
                    state = state.copy(dictionaries = state.dictionaries + (name to updated), variables = variables)
                    trace += "SIMULATED DICTIONARY PUT: " + name + "[" + key + "]"
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.DICTIONARY_REMOVE -> {
                    val name = node.config["dictionaryName"].orEmpty()
                    val key = resolveValue(node.config["key"].orEmpty(), state)
                    val entries = state.dictionaries[name].orEmpty()
                    if (name.isBlank() || key !in entries) return AutomationSimulationResult(false, trace, state, "Dictionary remove requires an existing key.")
                    val oldValue = entries.getValue(key)
                    val oldValueVariable = node.config["oldValueVariable"].orEmpty()
                    val variables = if (oldValueVariable.isBlank()) state.variables else state.variables + (oldValueVariable to oldValue)
                    state = state.copy(dictionaries = state.dictionaries + (name to (entries - key)), variables = variables)
                    trace += "SIMULATED DICTIONARY REMOVE: " + name + "[" + key + "]"
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.LOG_EVENT -> {
                    state = state.copy(simulatedLogEntries = state.simulatedLogEntries + 1)
                    trace += "SIMULATED LOG ENTRY #" + state.simulatedLogEntries
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.SHOW_NOTIFICATION,
                AutomationBlockType.OPEN_APP,
                AutomationBlockType.APP_KILL,
                AutomationBlockType.SET_WIFI_STATE,
                AutomationBlockType.SHOW_TOAST,
                AutomationBlockType.SET_BLUETOOTH_STATE,
                AutomationBlockType.SET_AIRPLANE_MODE_STATE,
                AutomationBlockType.HTTP_REQUEST,
                AutomationBlockType.SHELL_COMMAND,
                AutomationBlockType.OPEN_URL,
                AutomationBlockType.DIAL_NUMBER,
                AutomationBlockType.SHARE_TEXT,
                AutomationBlockType.SET_VOLUME,
                AutomationBlockType.VIBRATE,
                AutomationBlockType.SET_SCREEN_BRIGHTNESS -> {
                    val reason = "External side effect is not enabled in the virtual simulator: " + node.type.name
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                }
                AutomationBlockType.TRIGGER,
                AutomationBlockType.WIFI_CONNECTED,
                AutomationBlockType.WIFI_DISCONNECTED,
                AutomationBlockType.NETWORK_AVAILABLE,
                AutomationBlockType.NETWORK_LOST,
                AutomationBlockType.NETWORK_VALIDATED,
                AutomationBlockType.NETWORK_UNVALIDATED,
                AutomationBlockType.BATTERY_CHANGED,
                AutomationBlockType.POWER_CONNECTED,
                AutomationBlockType.POWER_DISCONNECTED,
                AutomationBlockType.SCREEN_STATE,
                AutomationBlockType.TIME_OF_DAY,
                AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.NOTIFICATION_RECEIVED,
                AutomationBlockType.SIGNIFICANT_MOTION,
                AutomationBlockType.DEVICE_PICKUP -> {
                    trace += "TRIGGER BLOCK: " + node.type.name
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.LABEL -> {
                    trace += "LABEL: " + node.config["label"].orEmpty()
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.UI_TAP_NODE,
                AutomationBlockType.UI_SET_TEXT,
                AutomationBlockType.UI_SET_CHECKED,
                AutomationBlockType.UI_SCROLL,
                AutomationBlockType.UI_GLOBAL_ACTION -> {
                    val reason = "UI automation is never executed in the sandbox; it requires the user-enabled Accessibility service and a separately approved live workflow."
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                }
                AutomationBlockType.ACTION -> {
                    val reason = "Generic action block has no concrete simulator implementation: " + node.title
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                }
                AutomationBlockType.SUBROUTINE,
                AutomationBlockType.FORK,
                AutomationBlockType.FIBER_STOP -> {
                    val reason = "Fiber control requires the cooperative graph runtime and is not simulated yet: " + node.type.name
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                }
                AutomationBlockType.OPAQUE_IMPORTED -> {
                    val reason = "Imported block is not decoded: " + node.title
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
                }
            }
            if (currentId == null) {
                return AutomationSimulationResult(false, trace + "FLOW STOPPED: no outgoing connector.", state, "Flow has an unconnected output.")
            }
        }
        return AutomationSimulationResult(false, trace + "BLOCKED: step budget exhausted.", state, "Maximum simulation steps exceeded.")
    }

    private fun expressionVariables(state: VirtualDeviceState): Map<String, String> =
        state.variables +
            state.arrays.mapValues { (_, values) -> AutomateExpressionEvaluator.toExpressionSource(values) } +
            state.dictionaries.mapValues { (_, entries) -> AutomateExpressionEvaluator.toExpressionSource(entries) }

    private fun putVariable(variables: Map<String, String>, name: String, value: String): Map<String, String> {
        val existing = variables.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
        return variables + (existing to value)
    }

    private fun createForEachState(node: AutomationNode, state: VirtualDeviceState): SimulationForEachState {
        val container = AutomateExpressionEvaluator.evaluate(
            node.config["container"].orEmpty(), expressionVariables(state)
        )
        val entries = when (container) {
            is List<*> -> container.toList().mapIndexed { index, value -> SimulationForEachEntry(value, index) }
            is Map<*, *> -> container.entries.toList().mapIndexed { index, entry ->
                SimulationForEachEntry(entry.value, index, AutomateExpressionEvaluator.stringify(entry.key))
            }
            is String -> container.codePoints().toArray().mapIndexed { index, codePoint ->
                SimulationForEachEntry(String(Character.toChars(codePoint)), index)
            }
            is java.math.BigInteger -> {
                require(container.signum() >= 0 && container <= java.math.BigInteger.valueOf(maxSteps.toLong())) {
                    "Numeric iteration count must be between 0 and $maxSteps."
                }
                (0 until container.toInt()).map { index -> SimulationForEachEntry(index.toDouble(), index) }
            }
            is Number -> {
                val count = container.toDouble()
                require(count.isFinite() && count >= 0.0 && count <= maxSteps && count % 1.0 == 0.0) {
                    "Numeric iteration count must be a whole number between 0 and $maxSteps."
                }
                (0 until count.toInt()).map { index -> SimulationForEachEntry(index.toDouble(), index) }
            }
            else -> throw IllegalArgumentException("Container must be an array, dictionary, text or iteration count.")
        }
        require(entries.size <= maxSteps) { "Container exceeds the simulation iteration safety budget ($maxSteps)." }
        return SimulationForEachState(entries)
    }

    private fun resolveValue(expression: String, state: VirtualDeviceState): String {
        val trimmed = expression.trim()
        if (trimmed.length >= 2 && ((trimmed.first() == '"' && trimmed.last() == '"') ||
                    (trimmed.first() == '\'' && trimmed.last() == '\''))) {
            return trimmed.substring(1, trimmed.length - 1)
        }
        return state.variables[trimmed] ?: trimmed
    }

    private fun edge(flow: AutomationFlow, nodeId: String, port: String): String? =
        flow.connections.firstOrNull { it.fromNodeId == nodeId && it.fromPort == port }?.toNodeId

    private fun hasPort(flow: AutomationFlow, nodeId: String, port: String): Boolean =
        flow.connections.any { it.fromNodeId == nodeId && it.fromPort == port }
}
