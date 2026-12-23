package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.SafeConditionExpression
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

data class RuntimeActionResult(val executed: Boolean, val message: String)

fun interface AutomationRuntimeActionDispatcher {
    suspend fun dispatch(node: AutomationNode, variables: Map<String, String>): RuntimeActionResult
}

data class SafeFlowExecutionResult(
    val completed: Boolean,
    val trace: List<String>,
    val variables: Map<String, String>,
    val blockedReason: String? = null,
    val stepsExecuted: Int = 0
)

/**
 * Executes the supported deterministic local subset of an AutomationFlow.
 * Device-control and external side effects require a separately approved provider;
 * absent providers fail closed. WAIT is cancellable and bounded for interactive runs.
 */
class AutomationFlowRuntime(
    private val actionDispatcher: AutomationRuntimeActionDispatcher,
    private val validator: AutomationFlowValidator = AutomationFlowValidator(),
    private val maxSteps: Int = 500,
    private val maxWaitMillis: Long = 60_000L
) {
    init {
        require(maxSteps in 1..5_000)
        require(maxWaitMillis in 1L..300_000L)
    }

    suspend fun execute(
        flow: AutomationFlow,
        trigger: String,
        initialVariables: Map<String, String> = emptyMap()
    ): SafeFlowExecutionResult {
        val validation = validator.validate(flow)
        if (!validation.valid) {
            val reason = validation.issues.joinToString { it.message }
            return blocked(listOf("BLOCKED: $reason"), initialVariables, reason, 0)
        }

        val entry = flow.nodes.firstOrNull { candidate ->
            if (candidate.type.family != "TRIGGER") return@firstOrNull false
            val expected = candidate.config["event"] ?: candidate.config["filter"] ?: candidate.type.name
            trigger == candidate.id || trigger == expected || trigger == candidate.type.name ||
                (candidate.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")
        } ?: return blocked(
            listOf("TRIGGER MISMATCH: no entry accepts '$trigger'."),
            initialVariables,
            "Trigger did not match an entry block.",
            0
        )

        val nodes = flow.nodes.associateBy { it.id }
        val variables = flow.variables.toMutableMap()
        initialVariables.forEach { (key, value) -> putVariable(variables, key, value) }
        val trace = mutableListOf("LOCAL RUNTIME: device-control and external actions are disabled.")
        trace += "TRIGGER MATCH: ${entry.type.name}"
        val visits = mutableMapOf<String, Int>()
        var current = edge(flow, entry.id, "NEXT")
        var steps = 0

        while (current != null && steps < maxSteps) {
            currentCoroutineContext().ensureActive()
            val node = nodes[current] ?: return blocked(trace, variables, "Connection points to a missing node.", steps)
            steps++
            val visitCount = (visits[node.id] ?: 0) + 1
            visits[node.id] = visitCount

            when (node.type) {
                AutomationBlockType.END -> {
                    trace += "FLOW END"
                    return SafeFlowExecutionResult(true, trace, variables.toMap(), stepsExecuted = steps)
                }
                AutomationBlockType.TRIGGER, AutomationBlockType.WIFI_CONNECTED,
                AutomationBlockType.WIFI_DISCONNECTED, AutomationBlockType.BATTERY_CHANGED,
                AutomationBlockType.POWER_CONNECTED, AutomationBlockType.SCREEN_STATE,
                AutomationBlockType.TIME_OF_DAY, AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.NOTIFICATION_RECEIVED -> {
                    trace += "ENTRY NODE: ${node.type.name}"
                    current = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> {
                    val expression = node.config["expression"].orEmpty()
                    val evaluated = SafeConditionExpression.evaluate(expression, variables)
                    if (!evaluated.success) return blocked(
                        trace, variables, "Condition could not be evaluated: ${evaluated.error}", steps
                    )
                    trace += "BRANCH ${node.id}: ${evaluated.value}"
                    current = edge(flow, node.id, if (evaluated.value) "YES" else "NO")
                }
                AutomationBlockType.CHECK_NETWORK,
                AutomationBlockType.CHECK_BATTERY,
                AutomationBlockType.CHECK_CHARGING,
                AutomationBlockType.CHECK_WIFI_SSID,
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val passed = evaluateDeviceCondition(node, variables)
                        ?: return blocked(trace, variables, "Required condition input is missing or invalid for ${node.type.name}.", steps)
                    trace += "CONDITION ${node.type.name}=$passed"
                    val hasBranches = flow.connections.any { it.fromNodeId == node.id && it.fromPort in setOf("YES", "NO") }
                    current = if (hasBranches) edge(flow, node.id, if (passed) "YES" else "NO")
                        else edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val name = node.config["name"].orEmpty()
                    val raw = node.config["value"] ?: return blocked(trace, variables, "SET_VARIABLE has no value.", steps)
                    if (name.isBlank()) return blocked(trace, variables, "SET_VARIABLE has no variable name.", steps)
                    val resolved = resolveValue(raw, variables)
                        ?: return blocked(trace, variables, "SET_VARIABLE references a missing variable.", steps)
                    putVariable(variables, name, resolved)
                    trace += "VARIABLE UPDATED: $name"
                    current = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.LOOP -> {
                    val limit = node.config["maxIterations"]?.toIntOrNull()
                        ?: return blocked(trace, variables, "LOOP has no iteration limit.", steps)
                    if (limit !in 1..100) return blocked(trace, variables, "LOOP limit must be between 1 and 100.", steps)
                    trace += "LOOP VISIT $visitCount / $limit"
                    current = edge(flow, node.id, if (visitCount <= limit) "NEXT" else "ERROR")
                }
                AutomationBlockType.WAIT -> {
                    val duration = node.config["durationMs"]?.toLongOrNull()
                        ?: return blocked(trace, variables, "WAIT duration is missing or invalid.", steps)
                    if (duration !in 1L..maxWaitMillis) {
                        return blocked(trace, variables, "WAIT is limited to 1–${maxWaitMillis} ms in an interactive local run.", steps)
                    }
                    trace += "WAIT: $duration ms (cancellable)"
                    delay(duration)
                    current = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.LOG_EVENT -> {
                    val outcome = try {
                        actionDispatcher.dispatch(node, variables.toMap())
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        return blocked(trace, variables, "LOG_EVENT failed: ${error.message ?: error.javaClass.simpleName}", steps)
                    }
                    trace += "LOG_EVENT: ${outcome.message}"
                    if (!outcome.executed) return blocked(trace, variables, outcome.message, steps)
                    current = edge(flow, node.id, "NEXT")
                }
                AutomationBlockType.DELAY_UNTIL -> return blocked(
                    trace, variables, "DELAY_UNTIL has no deterministic local condition contract.", steps
                )
                AutomationBlockType.OPAQUE_IMPORTED -> return blocked(
                    trace, variables, "Imported block is opaque and cannot execute: ${node.title}", steps
                )
                else -> {
                    val outcome = try {
                        actionDispatcher.dispatch(node, variables.toMap())
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        return blocked(trace, variables, "Action ${node.type.name} failed: ${error.message ?: error.javaClass.simpleName}", steps)
                    }
                    trace += "${node.type.name}: ${outcome.message}"
                    if (!outcome.executed) return blocked(trace, variables, outcome.message, steps)
                    current = edge(flow, node.id, "NEXT")
                }
            }

            if (current == null) return blocked(trace, variables, "Flow stopped at an unconnected output.", steps)
        }
        return blocked(trace, variables, "Maximum step budget ($maxSteps) exhausted.", steps)
    }

    private fun evaluateDeviceCondition(node: AutomationNode, variables: Map<String, String>): Boolean? {
        fun value(name: String) = variables.entries.firstOrNull { it.key.equals(name, true) }?.value
        return when (node.type) {
            AutomationBlockType.CHECK_NETWORK -> value("networkAvailable")?.toBooleanStrictOrNull()
            AutomationBlockType.CHECK_BATTERY -> {
                val battery = value("batteryPercent")?.toIntOrNull() ?: return null
                val threshold = node.config["thresholdPercent"]?.toIntOrNull() ?: 20
                if (battery !in 0..100 || threshold !in 0..100) null else battery <= threshold
            }
            AutomationBlockType.CHECK_CHARGING -> value("charging")?.toBooleanStrictOrNull()
            AutomationBlockType.CHECK_WIFI_SSID -> {
                val expected = node.config["ssid"].orEmpty()
                val actual = value("wifiSsid") ?: return null
                if (expected.isBlank()) null else actual == expected
            }
            AutomationBlockType.CHECK_TIME_RANGE -> {
                val expected = node.config["time"].orEmpty()
                val actual = value("timeRange") ?: return null
                if (expected.isBlank()) null else actual == expected
            }
            else -> null
        }
    }

    private fun resolveValue(raw: String, variables: Map<String, String>): String? {
        val trimmed = raw.trim()
        val reference = when {
            trimmed.startsWith("$" + "{") && trimmed.endsWith("}") -> trimmed.substring(2, trimmed.length - 1)
            trimmed.startsWith("$") -> trimmed.drop(1)
            else -> null
        }
        if (reference != null) return variables.entries.firstOrNull { it.key.equals(reference, true) }?.value
        return if (trimmed.length >= 2 &&
            ((trimmed.first() == '"' && trimmed.last() == '"') ||
                (trimmed.first() == '\'' && trimmed.last() == '\''))) {
            trimmed.substring(1, trimmed.length - 1)
        } else trimmed
    }

    private fun putVariable(variables: MutableMap<String, String>, name: String, value: String) {
        val existing = variables.keys.firstOrNull { it.equals(name, true) } ?: name
        variables[existing] = value
    }

    private fun edge(flow: AutomationFlow, nodeId: String, port: String): String? =
        flow.connections.firstOrNull { it.fromNodeId == nodeId && it.fromPort == port }?.toNodeId

    private fun blocked(trace: List<String>, variables: Map<String, String>, reason: String, steps: Int) =
        SafeFlowExecutionResult(false, trace + "BLOCKED: $reason", variables.toMap(), reason, steps)
}
