package com.maino.evolve.engine

import com.maino.evolve.accessibility.EvolveAccessibilityService
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode

data class WorkflowActionOutcome(val executed: Boolean, val message: String)

fun interface WorkflowActionDispatcher {
    fun dispatch(node: AutomationNode): WorkflowActionOutcome
}

fun interface WorkflowConditionEvaluator {
    fun evaluate(node: AutomationNode, variables: Map<String, String>): Boolean
}

data class WorkflowRuntimeResult(
    val completed: Boolean,
    val trace: List<String>,
    val variables: Map<String, String>,
    val blockedReason: String? = null
)

/**
 * Executes the validated graph in order. Device-specific side effects are delegated
 * to an injected dispatcher; unsupported operations fail closed and are reported.
 */
class AutomationFlowRuntime(
    private val actionDispatcher: WorkflowActionDispatcher,
    private val conditionEvaluator: WorkflowConditionEvaluator = WorkflowConditionEvaluator { node, vars ->
        val key = node.config["expression"].orEmpty()
        when (node.config["expressionTypeId"]) {
            "1" -> key.equals("true", ignoreCase = true)
            "104" -> key.toDoubleOrNull()?.let { it != 0.0 } == true
            "102" -> vars[key]?.equals("true", ignoreCase = true) == true
            else -> key.equals("true", ignoreCase = true) ||
                key.equals("false", ignoreCase = true).not() && vars[key]?.equals("true", ignoreCase = true) == true
        }
    },
    private val validator: AutomationFlowValidator = AutomationFlowValidator(),
    private val maxSteps: Int = 500
) {
    init { require(maxSteps in 1..5_000) }

    fun execute(
        flow: AutomationFlow,
        trigger: String,
        initialVariables: Map<String, String> = emptyMap()
    ): WorkflowRuntimeResult {
        val validation = validator.validate(flow)
        if (!validation.valid) {
            val reason = validation.issues.joinToString { it.message }
            return WorkflowRuntimeResult(false, listOf("BLOCKED: $reason"), initialVariables, reason)
        }
        val entry = flow.nodes.single { it.type.family == "TRIGGER" }
        val expected = entry.config["event"] ?: entry.config["filter"] ?: entry.type.name
        if (trigger != expected && trigger != entry.type.name &&
            !(entry.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")
        ) {
            return WorkflowRuntimeResult(false, listOf("TRIGGER MISMATCH: expected $expected, received $trigger"),
                initialVariables, "Trigger did not match.")
        }

        val nodes = flow.nodes.associateBy { it.id }
        val trace = mutableListOf("TRIGGER MATCH: $trigger")
        val visits = mutableMapOf<String, Int>()
        val variables = initialVariables.toMutableMap()
        var current = flow.connections.firstOrNull { it.fromNodeId == entry.id && it.fromPort == "NEXT" }?.toNodeId
        var steps = 0

        while (current != null && steps++ < maxSteps) {
            val node = nodes[current]
                ?: return blocked(trace, variables, "Connection references a missing block.")
            val count = (visits[node.id] ?: 0) + 1
            visits[node.id] = count
            if (count > 101) return blocked(trace, variables, "Per-block iteration limit reached.")

            when (node.type) {
                AutomationBlockType.END -> {
                    trace += "FLOW END"
                    return WorkflowRuntimeResult(true, trace, variables.toMap())
                }
                AutomationBlockType.LABEL -> {
                    trace += "LABEL: ${node.config["label"].orEmpty()}"
                    current = next(flow, node.id)
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val name = node.config["name"].orEmpty()
                    if (name.isBlank()) return blocked(trace, variables, "SET_VARIABLE has no variable name.")
                    variables[name] = node.config["value"].orEmpty()
                    trace += "VARIABLE UPDATED: $name"
                    current = next(flow, node.id)
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION,
                AutomationBlockType.CHECK_NETWORK, AutomationBlockType.CHECK_BATTERY,
                AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val passed = conditionEvaluator.evaluate(node, variables)
                    trace += "CONDITION ${node.type.name}=$passed"
                    val hasBranches = flow.connections.any { it.fromNodeId == node.id && it.fromPort == "YES" } ||
                        flow.connections.any { it.fromNodeId == node.id && it.fromPort == "NO" }
                    current = if (hasBranches) edge(flow, node.id, if (passed) "YES" else "NO") else next(flow, node.id)
                }
                AutomationBlockType.LOOP -> {
                    val limit = (node.config["maxIterations"]?.toIntOrNull() ?: 0).coerceIn(1, 100)
                    trace += "LOOP $count/$limit"
                    current = if (count <= limit) next(flow, node.id) else edge(flow, node.id, "ERROR")
                }
                AutomationBlockType.OPAQUE_IMPORTED -> return blocked(
                    trace, variables, "Imported block remains unsupported: ${node.title}"
                )
                AutomationBlockType.TRIGGER, AutomationBlockType.WIFI_CONNECTED,
                AutomationBlockType.WIFI_DISCONNECTED, AutomationBlockType.BATTERY_CHANGED,
                AutomationBlockType.POWER_CONNECTED, AutomationBlockType.SCREEN_STATE,
                AutomationBlockType.TIME_OF_DAY, AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.NOTIFICATION_RECEIVED -> {
                    trace += "TRIGGER NODE: ${node.type.name}"
                    current = next(flow, node.id)
                }
                else -> {
                    val outcome = try { actionDispatcher.dispatch(node) }
                    catch (error: Exception) {
                        return blocked(trace, variables, "Action ${node.type.name} threw: ${error.message ?: error.javaClass.simpleName}")
                    }
                    trace += "${node.type.name}: ${outcome.message}"
                    if (!outcome.executed) return blocked(trace, variables, outcome.message)
                    current = next(flow, node.id)
                }
            }
            if (current == null) return blocked(trace, variables, "Flow stopped at an unconnected output.")
        }
        return blocked(trace, variables, "Maximum workflow step budget ($maxSteps) exhausted.")
    }

    private fun next(flow: AutomationFlow, id: String) = edge(flow, id, "NEXT")
    private fun edge(flow: AutomationFlow, id: String, port: String) =
        flow.connections.firstOrNull { it.fromNodeId == id && it.fromPort == port }?.toNodeId

    private fun blocked(trace: List<String>, variables: Map<String, String>, reason: String) =
        WorkflowRuntimeResult(false, trace + "BLOCKED: $reason", variables.toMap(), reason)
}

/** Default UI dispatcher. Other Android capabilities can be added as separate providers. */
class AccessibilityWorkflowActionDispatcher(
    private val executor: AccessibilityActionExecutor = AccessibilityActionExecutor()
) : WorkflowActionDispatcher {
    override fun dispatch(node: AutomationNode): WorkflowActionOutcome {
        val action = (node.config["action"] ?: node.config["operation"] ?: node.title)
            .trim().uppercase()
        val request = when (action) {
            "TAP", "ACCESSIBILITY_TAP" -> {
                val x = node.config["x"]?.toFloatOrNull()
                val y = node.config["y"]?.toFloatOrNull()
                if (x == null || y == null) return WorkflowActionOutcome(false, "Tap requires numeric x and y coordinates.")
                AccessibilityAction.Tap(x, y, node.config["durationMillis"]?.toLongOrNull() ?: 80L)
            }
            "BACK", "PRESS_BACK" -> AccessibilityAction.Back
            "HOME", "PRESS_HOME" -> AccessibilityAction.Home
            else -> return WorkflowActionOutcome(false, "No installed capability provider handles action '$action'.")
        }
        val result = executor.execute(request)
        return WorkflowActionOutcome(result.executed, result.message)
    }
}
