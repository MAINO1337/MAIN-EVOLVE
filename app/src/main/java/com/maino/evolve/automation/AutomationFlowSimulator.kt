package com.maino.evolve.automation

data class VirtualDeviceState(
    val networkAvailable: Boolean = true,
    val batteryPercent: Int = 75,
    val charging: Boolean = false,
    val wifiSsid: String = "",
    val variables: Map<String, String> = emptyMap(),
    val simulatedLogEntries: Int = 0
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
                AutomationBlockType.SHELL_COMMAND -> {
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
                AutomationBlockType.ACTION -> {
                    trace += "SIMULATED ACTION: " + node.title
                    currentId = edge(flow, node.id, "NEXT")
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

    private fun edge(flow: AutomationFlow, nodeId: String, port: String): String? =
        flow.connections.firstOrNull { it.fromNodeId == nodeId && it.fromPort == port }?.toNodeId

    private fun hasPort(flow: AutomationFlow, nodeId: String, port: String): Boolean =
        flow.connections.any { it.fromNodeId == nodeId && it.fromPort == port }
}
