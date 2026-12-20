package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow

/** Cooperative graph executor for flows containing Subroutine, Fork or Fiber Stop. */
class WorkflowFiberGraphRuntime(
    private val actionDispatcher: WorkflowActionDispatcher,
    private val conditionEvaluator: WorkflowConditionEvaluator,
    private val maxSteps: Int = 500
) {
    private data class Item(val value: Any?, val index: Int, val key: String? = null)
    private data class EachState(val items: List<Item>, var next: Int = 0, var assigned: Boolean = false)
    private val collectionMutator = AutomationFlowRuntime(actionDispatcher, conditionEvaluator, maxSteps = maxSteps)
    init { require(maxSteps in 1..5_000) }

    fun execute(flow: AutomationFlow, trigger: String, initialVariables: Map<String, String>): WorkflowRuntimeResult {
        val triggerNode = flow.nodes.firstOrNull { it.type.family == "TRIGGER" && it.id == trigger }
            ?: flow.nodes.singleOrNull { it.type.family == "TRIGGER" }
            ?: return WorkflowRuntimeResult(false, listOf("BLOCKED: trigger entry is ambiguous."), initialVariables,
                "Trigger entry is ambiguous or missing.")
        val expected = triggerNode.config["event"] ?: triggerNode.config["filter"] ?: triggerNode.type.name
        if (trigger != triggerNode.id && trigger != expected && trigger != triggerNode.type.name &&
            !(triggerNode.type == AutomationBlockType.TRIGGER && trigger == "MANUAL")) {
            return WorkflowRuntimeResult(false, listOf("TRIGGER MISMATCH: expected " + expected + ", received " + trigger), initialVariables, "Trigger did not match.")
        }
        val nodes = flow.nodes.associateBy { it.id }
        val rootVars = linkedMapOf<String, String>()
        (flow.variables + initialVariables).forEach { (k, v) -> put(rootVars, k, v) }
        val first = edge(flow, triggerNode.id, "NEXT") ?: return WorkflowRuntimeResult(false, listOf("BLOCKED: trigger NEXT missing."), rootVars, "Trigger NEXT missing.")
        val coordinator = WorkflowFiberCoordinator("root", rootVars)
        coordinator.moveToNode("root", first)
        val trace = mutableListOf("TRIGGER MATCH: " + trigger)
        val visits = mutableMapOf<Pair<String, String>, Int>()
        val eachStates = mutableMapOf<Pair<String, String>, EachState>()
        val result = WorkflowFiberScheduler(maxSteps).run(coordinator) { fiber, fibers ->
            val id = fiber.currentNodeId ?: return@run WorkflowFiberStep.Fail("Fiber has no graph cursor: " + fiber.id)
            val node = nodes[id] ?: return@run WorkflowFiberStep.Fail("Missing graph node: " + id)
            val key = fiber.id to node.id
            val count = (visits[key] ?: 0) + 1
            visits[key] = count
            if (count > maxSteps) return@run WorkflowFiberStep.Fail("Per-node iteration limit reached: " + node.id)
            fun advance(port: String = "NEXT"): WorkflowFiberStep {
                val target = edge(flow, node.id, port) ?: return WorkflowFiberStep.Fail(node.type.name + " output is unconnected: " + port)
                fibers.moveToNode(fiber.id, target)
                return WorkflowFiberStep.Continue
            }
            fun evaluate(source: String): Any? = AutomateExpressionEvaluator.evaluate(source, fiber.variables)
            fun update(name: String, value: String) = fibers.updateVariable(fiber.id, name, value)
            try {
                when (node.type) {
                    AutomationBlockType.END -> { trace += "FIBER " + fiber.id + ": END"; WorkflowFiberStep.Complete }
                    AutomationBlockType.LABEL -> { trace += "LABEL " + node.config["label"].orEmpty(); advance() }
                    AutomationBlockType.SET_VARIABLE -> {
                        val name = node.config["name"].orEmpty()
                        require(name.isNotBlank()) { "SET_VARIABLE name is empty." }
                        update(name, AutomateExpressionEvaluator.stringify(evaluate(node.config["value"].orEmpty())))
                        advance()
                    }
                    AutomationBlockType.BRANCH, AutomationBlockType.CONDITION, AutomationBlockType.CHECK_NETWORK,
                    AutomationBlockType.CHECK_BATTERY, AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                    AutomationBlockType.CHECK_TIME_RANGE -> {
                        val passed = conditionEvaluator.evaluate(node, fiber.variables)
                        val branches = flow.connections.any { it.fromNodeId == node.id && (it.fromPort == "YES" || it.fromPort == "NO") }
                        trace += "CONDITION " + node.type.name + "=" + passed
                        advance(if (!branches) "NEXT" else if (passed) "YES" else "NO")
                    }
                    AutomationBlockType.LOOP -> {
                        val limit = (node.config["maxIterations"]?.toIntOrNull() ?: 0).coerceIn(1, 100)
                        trace += "LOOP " + count + "/" + limit
                        advance(if (count <= limit) "NEXT" else "ERROR")
                    }
                    AutomationBlockType.FOR_EACH -> {
                        val state = eachStates.getOrPut(key) {
                            val values = entries(evaluate(node.config["container"].orEmpty()))
                            require(values.size <= maxSteps) { "For Each exceeds safety limit." }
                            EachState(values)
                        }
                        val until = node.config["until"].orEmpty()
                        val stop = state.assigned && until.isNotBlank() && AutomateExpressionEvaluator.truthy(evaluate(until))
                        if (stop || state.next >= state.items.size) {
                            eachStates.remove(key); trace += "FOR EACH COMPLETE"; advance("OK")
                        } else {
                            val item = state.items[state.next++]; state.assigned = true
                            node.config["valueVariable"]?.takeIf { it.isNotBlank() }?.let { update(it, AutomateExpressionEvaluator.toExpressionSource(item.value)) }
                            node.config["indexVariable"]?.takeIf { it.isNotBlank() }?.let { update(it, item.index.toString() + ".0") }
                            node.config["keyVariable"]?.takeIf { it.isNotBlank() }?.let { update(it, AutomateExpressionEvaluator.toExpressionSource(item.key)) }
                            advance("DO")
                        }
                    }
                    AutomationBlockType.SUBROUTINE -> {
                        val childEntry = edge(flow, node.id, "NEW") ?: return@run WorkflowFiberStep.Fail("Subroutine NEW output missing.")
                        val continuation = edge(flow, node.id, "OK") ?: return@run WorkflowFiberStep.Fail("Subroutine OK output missing.")
                        fibers.moveToNode(fiber.id, continuation)
                        val returned = node.config["returnVariables"].orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        val child = fibers.startSubroutine(fiber.id, childId(fiber.id, node.id, count), returned, childEntry)
                        trace += "SUBROUTINE STARTED " + child.id
                        WorkflowFiberStep.Continue
                    }
                    AutomationBlockType.FORK -> {
                        val childEntry = edge(flow, node.id, "NEW") ?: return@run WorkflowFiberStep.Fail("Fork NEW output missing.")
                        val continuation = edge(flow, node.id, "OK") ?: return@run WorkflowFiberStep.Fail("Fork OK output missing.")
                        fibers.moveToNode(fiber.id, continuation)
                        val attached = node.config["stopWithParent"]?.toBooleanStrictOrNull() ?: true
                        val child = fibers.startFork(fiber.id, childId(fiber.id, node.id, count), attached, childEntry)
                        node.config["childFiberUriVariable"]?.takeIf { it.isNotBlank() }?.let { update(it, child.id) }
                        node.config["parentFiberUriVariable"]?.takeIf { it.isNotBlank() }?.let { fibers.updateVariable(child.id, it, fiber.id) }
                        trace += "FORK STARTED " + child.id
                        WorkflowFiberStep.Continue
                    }
                    AutomationBlockType.FIBER_STOP -> {
                        val expression = node.config["fiberUri"].orEmpty()
                        if (expression.isBlank()) {
                            trace += "FIBER STOP: no target configured; no-op"
                            advance()
                        } else {
                            val target = AutomateExpressionEvaluator.stringify(evaluate(expression)).trim('"')
                            require(target.isNotBlank()) { "Fiber Stop target is empty." }
                            fibers.stop(fiber.id, target)
                            trace += "FIBER STOPPED " + target
                            advance()
                        }
                    }
                    AutomationBlockType.ARRAY_ADD, AutomationBlockType.ARRAY_REMOVE, AutomationBlockType.ARRAY_SET,
                    AutomationBlockType.DICTIONARY_PUT, AutomationBlockType.DICTIONARY_REMOVE -> {
                        val local = fiber.variables.toMutableMap()
                        val error = if (node.type == AutomationBlockType.ARRAY_ADD ||
                            node.type == AutomationBlockType.ARRAY_REMOVE || node.type == AutomationBlockType.ARRAY_SET) {
                            collectionMutator.mutateArray(node, local)
                        } else collectionMutator.mutateDictionary(node, local)
                        if (error != null) WorkflowFiberStep.Fail(error)
                        else {
                            local.forEach { (name, value) -> update(name, value) }
                            trace += "COLLECTION UPDATED " + node.type.name
                            advance()
                        }
                    }
                    AutomationBlockType.OPAQUE_IMPORTED -> WorkflowFiberStep.Fail("Unsupported imported block: " + node.title)
                    AutomationBlockType.TRIGGER, AutomationBlockType.WIFI_CONNECTED, AutomationBlockType.WIFI_DISCONNECTED,
                    AutomationBlockType.BATTERY_CHANGED, AutomationBlockType.POWER_CONNECTED, AutomationBlockType.SCREEN_STATE,
                    AutomationBlockType.TIME_OF_DAY, AutomationBlockType.APP_FOREGROUND, AutomationBlockType.NOTIFICATION_RECEIVED -> advance()
                    else -> {
                        val outcome = if (actionDispatcher is ContextualWorkflowActionDispatcher) actionDispatcher.dispatch(node, fiber.variables) else actionDispatcher.dispatch(node)
                        trace += node.type.name + ": " + outcome.message
                        if (outcome.executed) advance() else WorkflowFiberStep.Fail(outcome.message)
                    }
                }
            } catch (error: Exception) { WorkflowFiberStep.Fail(error.message ?: error.javaClass.simpleName) }
        }
        val root = result.fibers.firstOrNull { it.kind == WorkflowFiberKind.ROOT }
        val reason = result.blockedReason ?: result.fibers.firstOrNull { it.status == WorkflowFiberStatus.FAILED }?.let { "Fiber " + it.id + " failed: " + it.failure.orEmpty() }
        return WorkflowRuntimeResult(result.completed, trace + if (result.completed) "ALL FIBERS COMPLETE" else "BLOCKED: " + reason.orEmpty(), root?.variables.orEmpty(), reason)
    }

    private fun edge(flow: AutomationFlow, node: String, port: String): String? =
        flow.connections.firstOrNull { it.fromNodeId == node && it.fromPort == port }?.toNodeId
    private fun put(map: MutableMap<String, String>, name: String, value: String) {
        val key = map.keys.firstOrNull { it.equals(name, true) } ?: name
        map[key] = value
    }
    private fun childId(parent: String, node: String, visit: Int): String =
        parent.take(20) + ":" + node.take(20) + ":" + visit
    private fun entries(value: Any?): List<Item> = when (value) {
        is AutomateTypedValue -> entries(value.value)
        is List<*> -> value.mapIndexed { i, v -> Item(v, i) }
        is Map<*, *> -> value.entries.mapIndexed { i, e -> Item(e.value, i, AutomateExpressionEvaluator.stringify(e.key)) }
        is String -> value.codePoints().toArray().mapIndexed { i, cp -> Item(String(Character.toChars(cp)), i) }
        is java.math.BigInteger -> { require(value.signum() >= 0 && value <= java.math.BigInteger.valueOf(maxSteps.toLong())); (0 until value.toInt()).map { Item(it.toDouble(), it) } }
        is Number -> { val n = value.toDouble(); require(n.isFinite() && n >= 0 && n <= maxSteps && n % 1.0 == 0.0); (0 until n.toInt()).map { Item(it.toDouble(), it) } }
        else -> throw IllegalArgumentException("For Each requires an array, dictionary, text or whole-number count.")
    }
}