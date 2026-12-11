package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.data.WorkflowRecord

/**
 * Converts only validated, single-path native flows into the legacy linear genome
 * representation. Branching, loops and side-effect blocks stay out of evolution
 * until the graph-native experiment engine can model them faithfully.
 */
class WorkflowGenomeAdapter(
    private val validator: AutomationFlowValidator = AutomationFlowValidator()
) {
    fun adapt(record: WorkflowRecord): WorkflowCandidate? {
        val raw = record.steps.trim()
        return if (raw.startsWith("{")) {
            runCatching { AutomationFlowCodec.decode(raw).copy(id = record.id) }.getOrNull()?.let(::adapt)
        } else {
            val steps = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            WorkflowCandidate(record.id, record.name, steps, 0)
                .takeIf { steps.isNotEmpty() }
        }
    }

    fun adapt(flow: AutomationFlow): WorkflowCandidate? {
        if (!validator.validate(flow).valid) return null
        val triggers = flow.nodes.filter { it.type.family == "TRIGGER" }
        val ends = flow.nodes.filter { it.type == AutomationBlockType.END }
        if (triggers.size != 1 || ends.size != 1) return null
        if (flow.nodes.any { it.type in setOf(
                AutomationBlockType.BRANCH,
                AutomationBlockType.CONDITION,
                AutomationBlockType.CHECK_CHARGING,
                AutomationBlockType.CHECK_WIFI_SSID,
                AutomationBlockType.CHECK_TIME_RANGE,
                AutomationBlockType.LOOP,
                AutomationBlockType.SET_VARIABLE,
                AutomationBlockType.SHOW_NOTIFICATION,
                AutomationBlockType.HTTP_REQUEST,
                AutomationBlockType.OPEN_APP,
                AutomationBlockType.SHELL_COMMAND,
                AutomationBlockType.OPAQUE_IMPORTED
            ) }) return null
        if (flow.connections.any { it.fromPort != "NEXT" }) return null

        val nodes = flow.nodes.associateBy { it.id }
        val outgoing = flow.connections.groupBy { it.fromNodeId }
        if (outgoing.any { (_, edges) -> edges.size > 1 }) return null
        var current = triggers.single()
        val ordered = mutableListOf(current)
        val visited = mutableSetOf(current.id)
        while (current.type != AutomationBlockType.END) {
            val nextId = outgoing[current.id]?.singleOrNull()?.toNodeId ?: return null
            if (!visited.add(nextId)) return null
            current = nodes[nextId] ?: return null
            ordered += current
        }
        if (visited.size != flow.nodes.size) return null

        val steps = ordered.mapNotNull { node ->
            when (node.type) {
                AutomationBlockType.TRIGGER -> node.config["eventType"]?.let { "TRIGGER:$it" }
                AutomationBlockType.WIFI_CONNECTED -> "TRIGGER:WIFI_CONNECTED"
                AutomationBlockType.WIFI_DISCONNECTED -> "TRIGGER:WIFI_DISCONNECTED"
                AutomationBlockType.BATTERY_CHANGED -> "TRIGGER:BATTERY_STATE"
                AutomationBlockType.POWER_CONNECTED -> "TRIGGER:POWER_CONNECTED"
                AutomationBlockType.SCREEN_STATE -> node.config["state"]?.uppercase()?.let { "TRIGGER:SCREEN_$it" }
                AutomationBlockType.APP_FOREGROUND -> "TRIGGER:APP_FOREGROUND"
                AutomationBlockType.CHECK_NETWORK -> "CHECK_NETWORK"
                AutomationBlockType.CHECK_BATTERY -> "CHECK_BATTERY"
                AutomationBlockType.WAIT -> "WAIT"
                AutomationBlockType.LOG_EVENT -> "RECORD_EVENT"
                AutomationBlockType.END -> "END"
                else -> null
            }
        }
        if (steps.size != ordered.size) return null
        return WorkflowCandidate(flow.id, flow.name, steps, 0)
            .takeIf { ExperimentEngine().evaluate(listOf(it)).single().valid }
    }
}
