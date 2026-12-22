package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import com.nexflow.core.flowschema.FlowExecution
import com.nexflow.core.automation.condition.ConditionEvaluator
import com.nexflow.core.automation.condition.ConditionGate
import com.nexflow.core.automation.condition.ConditionResult
import com.nexflow.core.automation.execution.FlowRunScheduler
import com.nexflow.core.automation.execution.ScheduledRun
import com.nexflow.core.automation.executor.ActionExecutor
import com.nexflow.core.automation.executor.ActionResult
import com.nexflow.core.automation.interpreter.FlowInterpreter
import com.nexflow.core.automation.interpreter.InterpreterResult
import com.nexflow.core.automation.interpreter.StepReport
import com.nexflow.core.automation.interpreter.SlidingWindowRateLimiter
import com.nexflow.core.automation.model.Action
import com.nexflow.core.automation.model.ActionType
import com.nexflow.core.automation.model.Condition
import com.nexflow.core.automation.model.ConditionType
import com.nexflow.core.automation.model.Flow
import com.nexflow.core.automation.model.Trigger
import com.nexflow.core.automation.model.TriggerLogic
import com.nexflow.core.automation.model.TriggerType
import com.nexflow.core.automation.model.Variable
import com.nexflow.core.automation.model.VariableType

/**
 * Runs the NexFlow upstream interpreter for the safe, linear subset of EVOLVE graphs.
 *
 * EVOLVE's AutomationFlow remains canonical. This adapter refuses branch/fiber/loop graphs
 * rather than flattening their semantics. Complex graphs continue through WorkflowFiberGraphRuntime.
 */
class NexFlowGraphRuntimeAdapter(
    private val validator: AutomationFlowValidator = AutomationFlowValidator()
) {
    companion object {
        // Shared across adapter instances so two workflows cannot manipulate the screen concurrently.
        private val screenRunScheduler = FlowRunScheduler()
        // Shared across adapter instances so repeated workflows cannot reset sensitive-action budgets.
        private val actionRateLimiter = SlidingWindowRateLimiter()
    }
    private val conditionTypes = mapOf(
        AutomationBlockType.CHECK_BATTERY to ConditionType.BATTERY_LEVEL,
        AutomationBlockType.CHECK_CHARGING to ConditionType.CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID to ConditionType.WIFI_CONNECTED,
        AutomationBlockType.CHECK_TIME_RANGE to ConditionType.TIME_RANGE
    )

    private val actionTypes = mapOf(
        AutomationBlockType.OPEN_APP to ActionType.OPEN_APP,
        AutomationBlockType.OPEN_URL to ActionType.OPEN_URL,
        AutomationBlockType.WAIT to ActionType.DELAY,
        AutomationBlockType.SET_VARIABLE to ActionType.SET_VARIABLE,
        AutomationBlockType.SHOW_NOTIFICATION to ActionType.NOTIFICATION,
        AutomationBlockType.SHOW_TOAST to ActionType.TOAST,
        AutomationBlockType.DIAL_NUMBER to ActionType.CALL_PHONE,
        AutomationBlockType.SHARE_TEXT to ActionType.SHARE,
        AutomationBlockType.SET_VOLUME to ActionType.VOLUME_ADJUST,
        AutomationBlockType.SET_SCREEN_BRIGHTNESS to ActionType.BRIGHTNESS_ADJUST,
        AutomationBlockType.SET_WIFI_STATE to ActionType.WIFI_TOGGLE,
        AutomationBlockType.SET_BLUETOOTH_STATE to ActionType.BLUETOOTH_TOGGLE,
        AutomationBlockType.SET_AIRPLANE_MODE_STATE to ActionType.AIRPLANE_TOGGLE,
        AutomationBlockType.HTTP_REQUEST to ActionType.HTTP_REQUEST,
        AutomationBlockType.UI_TAP_NODE to ActionType.UI_TAP,
        AutomationBlockType.UI_SET_TEXT to ActionType.UI_SET_TEXT,
        AutomationBlockType.UI_SET_CHECKED to ActionType.UI_SET_CHECKED,
        AutomationBlockType.UI_SCROLL to ActionType.UI_SCROLL_TO,
        AutomationBlockType.UI_GLOBAL_ACTION to ActionType.UI_GLOBAL_ACTION
    )

    fun supports(flow: AutomationFlow, selectedTriggerId: String? = null): Boolean {
        if (!validator.validate(flow).valid) return false
        // Automate's "=expression" language is not NexFlow's "{{variable}}" language.
        // Preserve source semantics by routing those graphs through EVOLVE's native interpreter.
        if (flow.nodes.any { node ->
                node.config.values.any { value -> value.trimStart().startsWith("=") }
            }
        ) return false
        val triggers = flow.nodes.filter { it.type.family == "TRIGGER" }
        val selected = selectedTriggerId?.let { id -> triggers.filter { it.id == id } }?.takeIf { it.isNotEmpty() } ?: triggers
        return selected.any { triggerNode ->
            val ordered = linearActionNodes(flow, triggerNode.id).getOrNull() ?: return@any false
            val firstActionIndex = ordered.indexOfFirst {
                it.type == AutomationBlockType.SET_VARIABLE || actionTypes.containsKey(it.type)
            }.let { if (it < 0) Int.MAX_VALUE else it }
            !ordered.withIndex().any { (index, node) ->
                node.type in conditionTypes && index > firstActionIndex
            } && ordered.all {
                it.type == AutomationBlockType.END || it.type == AutomationBlockType.LABEL ||
                    it.type == AutomationBlockType.SET_VARIABLE || conditionTypes.containsKey(it.type) ||
                    actionTypes.containsKey(it.type)
            }
        }
    }

    suspend fun execute(
        flow: AutomationFlow,
        trigger: String,
        dispatcher: WorkflowActionDispatcher,
        globalVariables: Map<String, String> = emptyMap(),
        isApprovalCurrent: () -> Boolean = { true },
        conditionEvaluator: WorkflowConditionEvaluator? = null
    ): WorkflowRuntimeResult {
        val validation = validator.validate(flow)
        if (!validation.valid) {
            val reason = validation.issues.joinToString("; ") { it.message }
            return WorkflowRuntimeResult(false, listOf("BLOCKED: $reason"), globalVariables, reason)
        }
        val triggerNode = flow.nodes.firstOrNull { it.type.family == "TRIGGER" && it.id == trigger }
            ?: flow.nodes.singleOrNull { it.type.family == "TRIGGER" }
            ?: return blocked(globalVariables, "NexFlow adapter requires a resolvable trigger entry.")
        val expected = triggerNode.config["event"] ?: triggerNode.config["filter"] ?: triggerNode.type.name
        if (trigger != triggerNode.id && trigger != expected && trigger != triggerNode.type.name &&
            !(triggerNode.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")
        ) return blocked(globalVariables, "Trigger mismatch: expected $expected, received $trigger.")

        val ordered = linearActionNodes(flow, triggerNode.id)
            .getOrElse { return blocked(globalVariables, it.message ?: "Graph is not a supported linear flow.") }

        val conditionNodes = ordered.filter { it.type in conditionTypes }
        if (conditionNodes.isNotEmpty() && conditionEvaluator == null) {
            return blocked(globalVariables, "NexFlow condition gate has no installed device-state evaluator.")
        }
        val conditions = conditionNodes.map { node ->
            val type = checkNotNull(conditionTypes[node.type])
            val config = when (node.type) {
                AutomationBlockType.CHECK_BATTERY -> mapOf(
                    "level" to (node.config["thresholdPercent"] ?: "20"),
                    "direction" to (node.config["direction"] ?: "BELOW")
                )
                AutomationBlockType.CHECK_CHARGING -> mapOf(
                    "state" to (node.config["state"] ?: "CHARGING")
                )
                AutomationBlockType.CHECK_WIFI_SSID -> mapOf(
                    "ssid" to node.config["ssid"].orEmpty(),
                    "state" to (node.config["state"] ?: "CONNECTED")
                )
                AutomationBlockType.CHECK_TIME_RANGE -> mapOf(
                    "start" to (node.config["startTime"] ?: node.config["start"].orEmpty()),
                    "end" to (node.config["endTime"] ?: node.config["end"].orEmpty())
                )
                else -> emptyMap()
            }
            val stateInverts = when (node.type) {
                AutomationBlockType.CHECK_CHARGING -> config["state"] == "NOT_CHARGING"
                AutomationBlockType.CHECK_WIFI_SSID -> config["state"] == "DISCONNECTED"
                else -> false
            }
            Condition(
                id = node.id,
                type = type.name,
                config = config,
                negate = (node.config["negate"]?.toBooleanStrictOrNull() == true) xor stateInverts
            )
        }
        val localVariables = flow.variables.filterKeys { !it.startsWith("g:") }
        val declaredGlobalVariables = flow.variables.filterKeys { it.startsWith("g:") }
            .mapKeys { it.key.removePrefix("g:") }
        val runtimeGlobals = declaredGlobalVariables + globalVariables
        val resultVariables = localVariables + runtimeGlobals.mapKeys { "g:${it.key}" }

        val actionNodes = ordered.mapNotNull { node ->
            if (node.type == AutomationBlockType.LABEL || node.type == AutomationBlockType.END ||
                node.type in conditionTypes
            ) return@mapNotNull null
            val type = actionTypes[node.type]
                ?: return blocked(globalVariables, "NexFlow adapter does not support ${node.type.name}; no action was executed.")
            Action(node.id, type, node.config, ordered.indexOf(node), true)
        }
        val originalNodes = ordered.associateBy { it.id }
        val executors = actionTypes.values.distinct().filter { it != ActionType.SET_VARIABLE }.associateWith { type ->
            object : ActionExecutor {
                override val supportedType: ActionType = type
                override suspend fun execute(action: Action, variables: MutableMap<String, String>): ActionResult {
                    if (!isApprovalCurrent()) return ActionResult.Failure("Workflow approval was revoked before the action.")
                    val original = originalNodes[action.id]
                        ?: return ActionResult.Failure("Action node no longer exists in the source graph.")
                    val resolved = original.copy(config = action.config)
                    val outcome = if (dispatcher is ContextualWorkflowActionDispatcher) {
                        dispatcher.dispatch(resolved, variables.toMap())
                    } else dispatcher.dispatch(resolved)
                    return if (outcome.executed) ActionResult.Completed(outcome.message)
                    else ActionResult.Failure(outcome.message)
                }
            }
        }

        val now = System.currentTimeMillis()
        val engineFlow = Flow(
            id = flow.id,
            schemaVersion = 1,
            name = flow.name,
            description = "Adapted from MAINO EVOLVE AutomationFlow.",
            author = null,
            tags = listOf("maino-evolve", "linear-adapter"),
            enabled = true,
            createdAt = now,
            updatedAt = now,
            triggers = listOf(Trigger("evolve-trigger", TriggerType.MANUAL, mapOf("event" to expected))),
            triggerLogic = TriggerLogic.ANY,
            conditions = conditions,
            actions = actionNodes,
            variables = localVariables.map { (name, value) -> Variable(name, VariableType.STRING, value) }
        )

        val trace = mutableListOf("NEXFLOW INTERPRETER: trigger matched")
        if (conditions.isNotEmpty()) {
            val evaluator = checkNotNull(conditionEvaluator)
            val conditionEvaluators = conditionTypes.values.distinct().associateWith { conditionType ->
                object : ConditionEvaluator {
                    override val supportedType: ConditionType = conditionType
                    override suspend fun isSatisfied(condition: Condition, variables: Map<String, String>): Boolean {
                        val source = conditionNodes.firstOrNull { it.id == condition.id }
                            ?: return false
                        val config = when (source.type) {
                            AutomationBlockType.CHECK_BATTERY -> {
                                val level = condition.config["level"] ?: "20"
                                val above = condition.config["direction"] == "ABOVE"
                                mapOf(
                                    "thresholdPercent" to level,
                                    "minLevel" to if (above) level else "0",
                                    "maxLevel" to if (above) "100" else level
                                )
                            }
                            AutomationBlockType.CHECK_CHARGING -> emptyMap()
                            AutomationBlockType.CHECK_WIFI_SSID -> mapOf("ssid" to condition.config["ssid"].orEmpty())
                            AutomationBlockType.CHECK_TIME_RANGE -> mapOf(
                                "startTime" to condition.config["start"].orEmpty(),
                                "endTime" to condition.config["end"].orEmpty()
                            )
                            else -> return false
                        }
                        val node = source.copy(config = config)
                        return evaluator.evaluate(node, variables)
                    }
                }
            }
            val conditionVariables = localVariables + runtimeGlobals.mapKeys { "g:${it.key}" }
            when (val gate = ConditionGate(conditionEvaluators).evaluate(conditions, conditionVariables)) {
                ConditionResult.Satisfied -> trace += "CONDITION GATE: all conditions satisfied"
                is ConditionResult.Unsatisfied -> return blocked(
                    globalVariables,
                    "Condition ${gate.condition.type} was not satisfied: ${gate.reason}"
                )
            }
        }
        val needsScreen = ordered.any {
            it.type in setOf(
                AutomationBlockType.UI_TAP_NODE,
                AutomationBlockType.UI_SET_TEXT,
                AutomationBlockType.UI_SET_CHECKED,
                AutomationBlockType.UI_SCROLL,
                AutomationBlockType.UI_GLOBAL_ACTION
            )
        }
        val scheduled = try {
            screenRunScheduler.run(
                execution = FlowExecution(),
                needsScreen = needsScreen
            ) {
                FlowInterpreter(executors, rateLimiter = actionRateLimiter).execute(
                    flow = engineFlow,
                    globalVariables = runtimeGlobals,
                    onStep = { report: StepReport ->
                        trace += buildString {
                            append(report.actionType.name).append(": ").append(report.status.name)
                            report.note?.let { append(" (").append(it).append(')') }
                            report.errorMessage?.let { append(" — ").append(it) }
                        }
                    }
                )
            }
        } catch (error: Exception) {
            return WorkflowRuntimeResult(
                completed = false,
                trace = trace + "BLOCKED: ${error.message ?: error.javaClass.simpleName}",
                variables = resultVariables,
                blockedReason = error.message ?: "NexFlow interpreter failed."
            )
        }
        val result = when (scheduled) {
            is ScheduledRun.Finished -> scheduled.result
            ScheduledRun.UiBusy -> return blocked(globalVariables, "Another workflow currently owns the accessibility screen session.")
            ScheduledRun.UiQueueFull -> return blocked(globalVariables, "Accessibility screen execution queue is full.")
            ScheduledRun.UiQueueTimedOut -> return blocked(globalVariables, "Timed out waiting for the accessibility screen session.")
            ScheduledRun.RunTimedOut -> return blocked(globalVariables, "Workflow exceeded its bounded execution time.")
            ScheduledRun.PauseTimedOut -> return blocked(globalVariables, "Workflow exceeded its permitted pause duration.")
        }
        return when (result) {
            InterpreterResult.Success -> WorkflowRuntimeResult(true, trace + "FLOW END", resultVariables)
            InterpreterResult.Cancelled -> WorkflowRuntimeResult(false, trace + "FLOW CANCELLED", resultVariables, "NexFlow flow was cancelled.")
            is InterpreterResult.Failure -> WorkflowRuntimeResult(false, trace + "FLOW FAILED: ${result.message}", resultVariables, result.message)
        }
    }

    private fun linearActionNodes(flow: AutomationFlow, triggerId: String): Result<List<AutomationNode>> = runCatching {
        val byId = flow.nodes.associateBy { it.id }
        val outgoing = flow.connections.groupBy { it.fromNodeId }
        require(outgoing.values.all { edges -> edges.size <= 1 && edges.all { it.fromPort == "NEXT" } }) {
            "Branching and multi-output graphs stay on EVOLVE's graph runtime."
        }
        var current = outgoing[triggerId]?.singleOrNull()?.toNodeId
        val visited = linkedSetOf<String>()
        val result = mutableListOf<AutomationNode>()
        while (current != null) {
            require(visited.add(current)) { "Cycle detected; use the graph runtime for loops." }
            val node = byId[current] ?: error("Connection references missing node $current.")
            result += node
            if (node.type == AutomationBlockType.END) break
            current = outgoing[node.id]?.singleOrNull()?.toNodeId
        }
        require(result.lastOrNull()?.type == AutomationBlockType.END) { "Linear flow must terminate with END." }
        val reachable = visited + triggerId
        require(flow.nodes.all { it.id in reachable }) { "Disconnected nodes cannot be silently omitted." }
        result
    }

    private fun blocked(variables: Map<String, String>, reason: String) =
        WorkflowRuntimeResult(false, listOf("BLOCKED: $reason"), variables.toMap(), reason)
}
