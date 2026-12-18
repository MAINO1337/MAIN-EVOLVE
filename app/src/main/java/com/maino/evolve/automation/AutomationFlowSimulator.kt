package com.maino.evolve.automation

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
        var steps = 0

        while (currentId != null && steps++ < maxSteps) {
            val node = byId[currentId]
                ?: return AutomationSimulationResult(false, trace, state, "Connection points to a missing block.")
            val visitCount = (visits[node.id] ?: 0) + 1
            visits[node.id] = visitCount
            if (visitCount > 101) {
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
                    val reason = "For Each requires the full typed workflow runtime; simulator execution is not yet implemented."
                    return AutomationSimulationResult(false, trace + "BLOCKED: " + reason, state, reason)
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
                AutomationBlockType.BATTERY_CHANGED,
                AutomationBlockType.POWER_CONNECTED,
                AutomationBlockType.SCREEN_STATE,
                AutomationBlockType.TIME_OF_DAY,
                AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.NOTIFICATION_RECEIVED -> {
                    trace += "TRIGGER BLOCK: " + node.type.name
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.LABEL -> {
                    trace += "LABEL: " + node.config["label"].orEmpty()
                    currentId = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.ACTION -> {
                    val reason = "Generic action block has no concrete simulator implementation: " + node.title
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
