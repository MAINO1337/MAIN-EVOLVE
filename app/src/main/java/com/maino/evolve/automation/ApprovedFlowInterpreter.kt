package com.maino.evolve.automation

import kotlinx.coroutines.delay
import com.maino.evolve.engine.WorkflowApprovalEngine
import com.maino.evolve.engine.WorkflowApprovalReceipt

data class RuntimeDeviceSnapshot(
    val networkAvailable: Boolean? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val wifiSsid: String? = null,
    val minutesAfterMidnight: Int? = null
)

data class RuntimeExecutionResult(
    val completed: Boolean,
    val trace: List<String>,
    val variables: Map<String, String>,
    val blockedReason: String? = null
)

/** Executes a safe subset of an approved graph. Unsupported device/external actions fail closed. */
class ApprovedFlowInterpreter(
    private val validator: AutomationFlowValidator = AutomationFlowValidator(),
    private val maxSteps: Int = 500,
    private val maxWaitMillis: Long = 10 * 60 * 1000L,
    private val onLocalLog: suspend (String) -> Unit = {}
) {
    suspend fun execute(
        flow: AutomationFlow,
        matchedTriggerNodeId: String,
        approvalReceipt: WorkflowApprovalReceipt,
        snapshot: RuntimeDeviceSnapshot = RuntimeDeviceSnapshot()
    ): RuntimeExecutionResult {
        if (!WorkflowApprovalEngine().isCurrent(flow, approvalReceipt)) {
            return blocked("Approval is missing, stale or does not match this workflow scope.", emptyMap())
        }
        val validation = validator.validate(flow)
        if (!validation.valid) return blocked(
            "Workflow validation failed: " + validation.issues.joinToString { it.message },
            emptyMap()
        )
        val byId = flow.nodes.associateBy { it.id }
        val trigger = byId[matchedTriggerNodeId]
            ?: return blocked("Matched trigger no longer exists.", emptyMap())
        if (trigger.type.family != "TRIGGER") return blocked("Matched block is not a trigger.", emptyMap())

        val outgoing = flow.connections.groupBy { it.fromNodeId }
        fun next(nodeId: String, port: String = "NEXT"): String? =
            outgoing[nodeId]?.firstOrNull { it.fromPort == port }?.toNodeId

        var variables = flow.variables.toMutableMap()
        var currentId = next(trigger.id)
        val visits = mutableMapOf<String, Int>()
        val trace = mutableListOf("APPROVED TRIGGER MATCHED: ${trigger.type.name}")
        var steps = 0

        while (currentId != null && steps++ < maxSteps) {
            val node = byId[currentId] ?: return blocked("Connection points to a missing block.", variables, trace)
            val visitsForNode = (visits[node.id] ?: 0) + 1
            visits[node.id] = visitsForNode

            when (node.type) {
                AutomationBlockType.END -> {
                    trace += "EXECUTION COMPLETED"
                    return RuntimeExecutionResult(true, trace, variables.toMap())
                }
                AutomationBlockType.CHECK_NETWORK -> {
                    val value = snapshot.networkAvailable
                        ?: return blocked("Network state is unavailable; condition failed closed.", variables, trace)
                    trace += "CHECK_NETWORK=$value"
                    currentId = conditionNext(node.id, value, outgoing)
                        ?: return blocked("Network condition output is not connected.", variables, trace)
                }
                AutomationBlockType.CHECK_BATTERY -> {
                    val battery = snapshot.batteryPercent
                        ?: return blocked("Battery state is unavailable; condition failed closed.", variables, trace)
                    val threshold = node.config["thresholdPercent"]?.toIntOrNull() ?: 20
                    val passed = battery <= threshold
                    trace += "CHECK_BATTERY=$passed"
                    currentId = conditionNext(node.id, passed, outgoing)
                        ?: return blocked("Battery condition output is not connected.", variables, trace)
                }
                AutomationBlockType.CHECK_CHARGING -> {
                    val charging = snapshot.charging
                        ?: return blocked("Charging state is unavailable; condition failed closed.", variables, trace)
                    trace += "CHECK_CHARGING=$charging"
                    currentId = conditionNext(node.id, charging, outgoing)
                        ?: return blocked("Charging condition output is not connected.", variables, trace)
                }
                AutomationBlockType.CHECK_WIFI_SSID -> {
                    val ssid = snapshot.wifiSsid
                        ?: return blocked("Wi-Fi name is unavailable; condition failed closed.", variables, trace)
                    val passed = ssid == node.config["ssid"]
                    trace += "CHECK_WIFI_SSID=$passed"
                    currentId = conditionNext(node.id, passed, outgoing)
                        ?: return blocked("Wi-Fi condition output is not connected.", variables, trace)
                }
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val minute = snapshot.minutesAfterMidnight
                        ?: return blocked("Local time is unavailable; condition failed closed.", variables, trace)
                    val range = parseTimeRange(node.config["time"].orEmpty())
                        ?: return blocked("Time range is malformed.", variables, trace)
                    val passed = if (range.first <= range.second) minute in range.first..range.second
                        else minute >= range.first || minute <= range.second
                    trace += "CHECK_TIME_RANGE=$passed"
                    currentId = conditionNext(node.id, passed, outgoing)
                        ?: return blocked("Time condition output is not connected.", variables, trace)
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> {
                    val expression = node.config["expression"].orEmpty()
                    val passed = AutomationExpressionEvaluator.evaluate(expression, variables)
                        ?: return blocked("Condition is invalid or unresolved: $expression", variables, trace)
                    trace += "BRANCH $expression => $passed"
                    currentId = next(node.id, if (passed) "YES" else "NO")
                        ?: return blocked("Branch output is not connected.", variables, trace)
                }
                AutomationBlockType.LOOP -> {
                    val limit = node.config["maxIterations"]?.toIntOrNull()
                        ?: return blocked("Loop limit is missing.", variables, trace)
                    if (limit !in 1..100) return blocked("Loop limit is outside 1..100.", variables, trace)
                    trace += "LOOP ${visitsForNode}/$limit"
                    currentId = next(node.id, if (visitsForNode <= limit) "NEXT" else "ERROR")
                        ?: return blocked("Loop output is not connected.", variables, trace)
                }
                AutomationBlockType.WAIT -> {
                    val duration = node.config["durationMs"]?.toLongOrNull()
                        ?: return blocked("Wait duration is missing.", variables, trace)
                    if (duration !in 1L..maxWaitMillis) return blocked("Wait duration exceeds runtime limit.", variables, trace)
                    trace += "WAIT ${duration}ms"
                    delay(duration)
                    currentId = next(node.id)
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val name = node.config["name"].orEmpty()
                    if (!Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$").matches(name)) {
                        return blocked("Variable name is invalid.", variables, trace)
                    }
                    variables[name] = node.config["value"].orEmpty()
                    trace += "SET_VARIABLE $name"
                    currentId = next(node.id)
                }
                AutomationBlockType.LOG_EVENT -> {
                    onLocalLog(node.config["message"].orEmpty().take(500))
                    trace += "LOCAL_LOG_RECORDED"
                    currentId = next(node.id)
                }
                AutomationBlockType.SHOW_NOTIFICATION,
                AutomationBlockType.OPEN_APP,
                AutomationBlockType.HTTP_REQUEST,
                AutomationBlockType.SHELL_COMMAND,
                AutomationBlockType.ACTION,
                AutomationBlockType.DELAY_UNTIL,
                AutomationBlockType.OPAQUE_IMPORTED -> {
                    return blocked("Block ${node.type.name} is not supported by the safe runtime.", variables, trace)
                }
                else -> return blocked("Unexpected trigger block inside workflow path.", variables, trace)
            }
            if (currentId == null) return blocked("Workflow path ended without an END block.", variables, trace)
        }
        return blocked("Runtime step budget exhausted.", variables, trace)
    }

    private fun conditionNext(
        nodeId: String,
        passed: Boolean,
        outgoing: Map<String, List<AutomationConnection>>
    ): String? {
        val edges = outgoing[nodeId].orEmpty()
        return if (edges.any { it.fromPort == "YES" || it.fromPort == "NO" }) {
            edges.firstOrNull { it.fromPort == if (passed) "YES" else "NO" }?.toNodeId
        } else edges.firstOrNull { it.fromPort == "NEXT" }?.toNodeId
    }

    private fun parseTimeRange(value: String): Pair<Int, Int>? {
        val parts = value.split('-', limit = 2)
        if (parts.size != 2) return null
        fun parse(value: String): Int? {
            val time = value.trim().split(':')
            if (time.size != 2) return null
            val hour = time[0].toIntOrNull() ?: return null
            val minute = time[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }
        val start = parse(parts[0]) ?: return null
        val end = parse(parts[1]) ?: return null
        return start to end
    }

    private fun blocked(
        reason: String,
        variables: Map<String, String>,
        trace: List<String> = emptyList()
    ) = RuntimeExecutionResult(false, trace + "BLOCKED: $reason", variables.toMap(), reason)
}
