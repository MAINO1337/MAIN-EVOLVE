package com.maino.evolve.engine

import com.maino.evolve.accessibility.EvolveAccessibilityService
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import java.time.LocalTime

data class WorkflowActionOutcome(val executed: Boolean, val message: String)

fun interface WorkflowActionDispatcher {
    fun dispatch(node: AutomationNode): WorkflowActionOutcome
}

/** Optional dispatcher contract for actions whose expressions depend on fiber variables. */
interface ContextualWorkflowActionDispatcher : WorkflowActionDispatcher {
    fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome
    override fun dispatch(node: AutomationNode): WorkflowActionOutcome = dispatch(node, emptyMap())
}

fun interface WorkflowConditionEvaluator {
    fun evaluate(node: AutomationNode, variables: Map<String, String>): Boolean
}

private fun runtimeVariable(variables: Map<String, String>, name: String): String? =
    variables.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

private fun evaluateRuntimeCondition(node: AutomationNode, variables: Map<String, String>): Boolean =
    when (node.type) {
        AutomationBlockType.CHECK_NETWORK ->
            runtimeVariable(variables, "networkAvailable")?.toBooleanStrictOrNull() ?: false
        AutomationBlockType.CHECK_BATTERY -> {
            val battery = runtimeVariable(variables, "batteryPercent")?.toDoubleOrNull() ?: return false
            val threshold = node.config["thresholdPercent"]?.toDoubleOrNull() ?: 20.0
            battery in 0.0..100.0 && threshold in 0.0..100.0 && battery <= threshold
        }
        AutomationBlockType.CHECK_CHARGING ->
            runtimeVariable(variables, "charging")?.toBooleanStrictOrNull() ?: false
        AutomationBlockType.CHECK_WIFI_SSID -> {
            val expected = node.config["ssid"].orEmpty()
            val actual = runtimeVariable(variables, "wifiSsid").orEmpty()
            expected.isNotBlank() && actual.isNotBlank() && actual == expected
        }
        AutomationBlockType.CHECK_TIME_RANGE -> runCatching {
            val now = LocalTime.parse(runtimeVariable(variables, "localTime").orEmpty())
            val start = LocalTime.parse(node.config["startTime"].orEmpty())
            val end = LocalTime.parse(node.config["endTime"].orEmpty())
            if (start <= end) !now.isBefore(start) && !now.isAfter(end)
            else !now.isBefore(start) || !now.isAfter(end)
        }.getOrDefault(false)
        else -> {
            val expression = node.config["expression"].orEmpty()
            AutomateExpressionEvaluator.truthy(AutomateExpressionEvaluator.evaluate(expression, variables))
        }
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
private data class ForEachEntry(val value: Any?, val index: Int, val key: String? = null)
private data class ForEachState(
    val entries: List<ForEachEntry>,
    var nextIndex: Int = 0,
    var currentAssigned: Boolean = false
)

class AutomationFlowRuntime(
    private val actionDispatcher: WorkflowActionDispatcher,
    private val conditionEvaluator: WorkflowConditionEvaluator = WorkflowConditionEvaluator(::evaluateRuntimeCondition),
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
        if (flow.nodes.any { it.type == AutomationBlockType.SUBROUTINE ||
                it.type == AutomationBlockType.FORK || it.type == AutomationBlockType.FIBER_STOP }) {
            return WorkflowFiberGraphRuntime(actionDispatcher, conditionEvaluator, maxSteps)
                .execute(flow, trigger, initialVariables)
        }
        val entry = flow.nodes.firstOrNull { it.type.family == "TRIGGER" && it.id == trigger }
            ?: flow.nodes.singleOrNull { it.type.family == "TRIGGER" }
            ?: return WorkflowRuntimeResult(false, listOf("BLOCKED: trigger entry is ambiguous."), initialVariables,
                "Trigger entry is ambiguous or missing.")
        val expected = entry.config["event"] ?: entry.config["filter"] ?: entry.type.name
        if (trigger != entry.id && trigger != expected && trigger != entry.type.name &&
            !(entry.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")
        ) {
            return WorkflowRuntimeResult(false, listOf("TRIGGER MISMATCH: expected $expected, received $trigger"),
                initialVariables, "Trigger did not match.")
        }

        val nodes = flow.nodes.associateBy { it.id }
        val trace = mutableListOf("TRIGGER MATCH: $trigger")
        val visits = mutableMapOf<String, Int>()
        val forEachStates = mutableMapOf<String, ForEachState>()
        // Flow-declared defaults are loaded first; event/session values override them
        // using Automate's case-insensitive variable identity rules.
        val variables = flow.variables.toMutableMap()
        initialVariables.forEach { (name, value) -> putVariable(variables, name, value) }
        var current = flow.connections.firstOrNull { it.fromNodeId == entry.id && it.fromPort == "NEXT" }?.toNodeId
        var steps = 0

        while (current != null && steps++ < maxSteps) {
            if (Thread.currentThread().isInterrupted) {
                return blocked(trace, variables, "Workflow execution was cancelled or interrupted.")
            }
            val node = nodes[current]
                ?: return blocked(trace, variables, "Connection references a missing block.")
            val count = (visits[node.id] ?: 0) + 1
            visits[node.id] = count
            if (count > maxSteps) return blocked(trace, variables, "Per-block iteration limit reached.")

            when (node.type) {
                AutomationBlockType.END -> {
                    trace += "FLOW END"
                    return WorkflowRuntimeResult(true, trace, variables.toMap())
                }
                AutomationBlockType.LABEL -> {
                    trace += "LABEL: ${node.config["label"].orEmpty()}"
                    current = next(flow, node.id)
                }
                AutomationBlockType.ARRAY_ADD, AutomationBlockType.ARRAY_REMOVE,
                AutomationBlockType.ARRAY_SET -> {
                    val error = mutateArray(node, variables)
                    if (error != null) return blocked(trace, variables, error)
                    trace += "ARRAY UPDATED: ${node.config["arrayName"].orEmpty()}"
                    current = next(flow, node.id)
                }
                AutomationBlockType.DICTIONARY_PUT, AutomationBlockType.DICTIONARY_REMOVE -> {
                    val error = mutateDictionary(node, variables)
                    if (error != null) return blocked(trace, variables, error)
                    trace += "DICTIONARY UPDATED: ${node.config["dictionaryName"].orEmpty()}"
                    current = next(flow, node.id)
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val name = node.config["name"].orEmpty()
                    if (name.isBlank()) return blocked(trace, variables, "SET_VARIABLE has no variable name.")
                    val source = node.config["value"].orEmpty()
                    val evaluated = try {
                        AutomateExpressionEvaluator.evaluate(source, variables)
                    } catch (error: Exception) {
                        return blocked(
                            trace,
                            variables,
                            "SET_VARIABLE expression for '$name' is invalid: ${error.message ?: "unsupported expression"}"
                        )
                    }
                    putVariable(variables, name, AutomateExpressionEvaluator.stringify(evaluated))
                    trace += "VARIABLE UPDATED: $name"
                    current = next(flow, node.id)
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION,
                AutomationBlockType.CHECK_NETWORK, AutomationBlockType.CHECK_BATTERY,
                AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val passed = try {
                        conditionEvaluator.evaluate(node, variables)
                    } catch (error: Exception) {
                        return blocked(
                            trace,
                            variables,
                            "Condition ${node.type.name} could not be evaluated: ${error.message ?: "invalid expression"}"
                        )
                    }
                    trace += "CONDITION ${node.type.name}=$passed"
                    val hasBranches = flow.connections.any { it.fromNodeId == node.id && it.fromPort == "YES" } ||
                        flow.connections.any { it.fromNodeId == node.id && it.fromPort == "NO" }
                    current = if (hasBranches) edge(flow, node.id, if (passed) "YES" else "NO") else next(flow, node.id)
                }
                AutomationBlockType.FOR_EACH -> {
                    val state = try {
                        forEachStates.getOrPut(node.id) { createForEachState(node, variables) }
                    } catch (error: Exception) {
                        return blocked(trace, variables, "For Each container is invalid: ${error.message ?: "unsupported container"}")
                    }
                    val until = node.config["until"].orEmpty()
                    val stop = if (state.currentAssigned && until.isNotBlank()) {
                        try {
                            AutomateExpressionEvaluator.truthy(AutomateExpressionEvaluator.evaluate(until, variables))
                        } catch (error: Exception) {
                            return blocked(trace, variables, "For Each Until expression is invalid: ${error.message ?: "unsupported expression"}")
                        }
                    } else false
                    if (stop || state.nextIndex >= state.entries.size) {
                        forEachStates.remove(node.id)
                        trace += if (stop) "FOR EACH STOPPED BY UNTIL" else "FOR EACH COMPLETE"
                        current = edge(flow, node.id, "OK")
                        if (current == null) {
                            trace += "FLOW END"
                            return WorkflowRuntimeResult(true, trace, variables.toMap())
                        }
                    } else {
                        val entry = state.entries[state.nextIndex++]
                        state.currentAssigned = true
                        node.config["valueVariable"]?.takeIf { it.isNotBlank() }?.let {
                            putVariable(variables, it, AutomateExpressionEvaluator.toExpressionSource(entry.value))
                        }
                        node.config["indexVariable"]?.takeIf { it.isNotBlank() }?.let {
                            putVariable(variables, it, entry.index.toString() + ".0")
                        }
                        node.config["keyVariable"]?.takeIf { it.isNotBlank() }?.let {
                            putVariable(variables, it, AutomateExpressionEvaluator.toExpressionSource(entry.key))
                        }
                        trace += "FOR EACH ENTRY ${entry.index}"
                        current = edge(flow, node.id, "DO")
                    }
                }
                AutomationBlockType.LOOP -> {
                    val limit = (node.config["maxIterations"]?.toIntOrNull() ?: 0).coerceIn(1, 100)
                    trace += "LOOP $count/$limit"
                    current = if (count <= limit) next(flow, node.id) else edge(flow, node.id, "ERROR")
                }
                AutomationBlockType.SUBROUTINE,
                AutomationBlockType.FORK,
                AutomationBlockType.FIBER_STOP -> return blocked(
                    trace, variables, "Fiber control block ${node.type.name} is modelled but graph-level fiber execution is not integrated yet."
                )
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
                    val outcome = try {
                        if (actionDispatcher is ContextualWorkflowActionDispatcher) {
                            actionDispatcher.dispatch(node, variables.toMap())
                        } else actionDispatcher.dispatch(node)
                    }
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

    /** Automate variable identifiers are case-insensitive while their display spelling is preserved. */
    private fun variableValue(variables: Map<String, String>, name: String): String? =
        variables.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    private fun putVariable(variables: MutableMap<String, String>, name: String, value: String) {
        require(name.isNotBlank()) { "Variable name cannot be blank." }
        val storedName = variables.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
        variables[storedName] = value
    }

    private fun evaluateField(source: String, variables: Map<String, String>): Any? {
        if (source.isBlank()) return null
        return AutomateExpressionEvaluator.evaluate(source, variables)
    }

    private fun createForEachState(node: AutomationNode, variables: Map<String, String>): ForEachState {
        val container = evaluateField(node.config["container"].orEmpty(), variables)
        val entries = when (container) {
            is AutomateTypedValue -> createForEachEntries(container.value)
            else -> createForEachEntries(container)
        }
        require(entries.size <= maxSteps) { "Container exceeds the per-run iteration safety budget ($maxSteps)." }
        return ForEachState(entries)
    }

    private fun createForEachEntries(container: Any?): List<ForEachEntry> = when (container) {
        is List<*> -> container.toList().mapIndexed { index, value -> ForEachEntry(value, index) }
        is Map<*, *> -> container.entries.toList().mapIndexed { index, entry ->
            ForEachEntry(entry.value, index, AutomateExpressionEvaluator.stringify(entry.key))
        }
        is String -> container.codePoints().toArray().mapIndexed { index, codePoint ->
            ForEachEntry(String(Character.toChars(codePoint)), index)
        }
        is java.math.BigInteger -> {
            require(container.signum() >= 0 && container <= java.math.BigInteger.valueOf(maxSteps.toLong())) {
                "Numeric iteration count must be between 0 and $maxSteps."
            }
            (0 until container.toInt()).map { index -> ForEachEntry(index.toDouble(), index) }
        }
        is Number -> {
            val count = container.toDouble()
            require(count.isFinite() && count >= 0.0 && count <= maxSteps && count % 1.0 == 0.0) {
                "Numeric iteration count must be a whole number between 0 and $maxSteps."
            }
            (0 until count.toInt()).map { index -> ForEachEntry(index.toDouble(), index) }
        }
        else -> throw IllegalArgumentException("Container must be an array, dictionary, text or iteration count.")
    }

    private fun mutableArray(name: String, variables: Map<String, String>): MutableList<Any?> {
        require(name.isNotBlank()) { "Array action has no array variable name." }
        val raw = variableValue(variables, name) ?: return mutableListOf()
        val value = AutomateExpressionEvaluator.evaluate(raw, variables)
        return (value as? List<*>)?.toMutableList() ?: mutableListOf()
    }

    internal fun mutateArray(node: AutomationNode, variables: MutableMap<String, String>): String? = runCatching {
        val name = node.config["arrayName"].orEmpty()
        val values = mutableArray(name, variables)
        val rawIndex = node.config["index"].orEmpty()
        val indexValue = if (rawIndex.isBlank()) null else evaluateField(rawIndex, variables)
        val index = when (indexValue) {
            null -> if (node.type == AutomationBlockType.ARRAY_REMOVE) 0 else values.size
            is Number -> indexValue.toInt().let { if (it < 0) values.size + it else it }
            else -> throw IllegalArgumentException("Array index is not numeric.")
        }
        when (node.type) {
            AutomationBlockType.ARRAY_ADD -> {
                require(index >= 0) { "Array insertion index is out of range." }
                while (values.size < index) values.add(null)
                values.add(index, evaluateField(node.config["value"].orEmpty(), variables))
            }
            AutomationBlockType.ARRAY_SET -> {
                require(index >= 0) { "Array replacement index is out of range." }
                while (values.size < index) values.add(null)
                if (index == values.size) values.add(evaluateField(node.config["value"].orEmpty(), variables))
                else values[index] = evaluateField(node.config["value"].orEmpty(), variables)
            }
            AutomationBlockType.ARRAY_REMOVE -> {
                require(index in values.indices) { "Array removal index is out of range." }
                val removed = values.removeAt(index)
                node.config["oldValueVariable"]?.takeIf { it.isNotBlank() }?.let {
                    putVariable(variables, it, AutomateExpressionEvaluator.toExpressionSource(removed))
                }
            }
            else -> Unit
        }
        putVariable(variables, name, AutomateExpressionEvaluator.toExpressionSource(values))
        null
    }.getOrElse { it.message ?: "Array action failed." }

    internal fun mutateDictionary(node: AutomationNode, variables: MutableMap<String, String>): String? = runCatching {
        val name = node.config["dictionaryName"].orEmpty()
        require(name.isNotBlank()) { "Dictionary action has no dictionary variable name." }
        val raw = variableValue(variables, name)
        val current = raw?.let { AutomateExpressionEvaluator.evaluate(it, variables) }
        val dictionary = (current as? Map<*, *>)?.entries?.associate { it.key to it.value }?.toMutableMap()
            ?: mutableMapOf<Any?, Any?>()
        val key = AutomateExpressionEvaluator.stringify(evaluateField(node.config["key"].orEmpty(), variables))
        when (node.type) {
            AutomationBlockType.DICTIONARY_PUT -> {
                val rawValue = evaluateField(node.config["value"].orEmpty(), variables)
                val conversionType = node.config["valueType"]?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
                val storedValue = if (conversionType == null) rawValue
                    else AutomateTypedValue(rawValue, conversionType)
                val old = dictionary.put(key, storedValue)
                node.config["oldValueVariable"]?.takeIf { it.isNotBlank() }?.let {
                    putVariable(variables, it, AutomateExpressionEvaluator.toExpressionSource(old))
                }
            }
            AutomationBlockType.DICTIONARY_REMOVE -> {
                val old = dictionary.remove(key)
                node.config["oldValueVariable"]?.takeIf { it.isNotBlank() }?.let {
                    putVariable(variables, it, AutomateExpressionEvaluator.toExpressionSource(old))
                }
            }
            else -> Unit
        }
        putVariable(variables, name, AutomateExpressionEvaluator.toExpressionSource(dictionary))
        null
    }.getOrElse { it.message ?: "Dictionary action failed." }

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
