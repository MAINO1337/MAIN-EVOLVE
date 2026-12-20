package com.maino.evolve.automation

import com.maino.evolve.terminal.ShellCommandPolicy

class AutomationFlowValidator {
    fun validate(flow: AutomationFlow): FlowValidationResult {
        val issues = mutableListOf<FlowValidationIssue>()
        if (flow.name.isBlank()) issues += FlowValidationIssue("NAME_EMPTY", "Flow name cannot be empty.")
        if (flow.nodes.isEmpty()) issues += FlowValidationIssue("NO_BLOCKS", "Add at least one block.")
        if (flow.nodes.size > 250) issues += FlowValidationIssue("TOO_MANY_BLOCKS", "A flow is limited to 250 blocks.")
        if (flow.connections.size > 750) issues += FlowValidationIssue("TOO_MANY_CONNECTIONS", "A flow is limited to 750 connections.")
        if (flow.nodes.any { it.id.isBlank() }) issues += FlowValidationIssue("EMPTY_BLOCK_ID", "Every block must have a non-empty ID.")
        val ids = flow.nodes.map { it.id }
        if (ids.size != ids.distinct().size) issues += FlowValidationIssue("DUPLICATE_IDS", "Block IDs must be unique.")
        val idSet = ids.toSet()
        flow.connections.forEach { edge ->
            if (edge.fromNodeId !in idSet || edge.toNodeId !in idSet) {
                issues += FlowValidationIssue("DANGLING_EDGE", "A connection references a missing block.")
            }
            if (edge.fromPort !in setOf("NEXT", "YES", "NO", "ERROR")) {
                issues += FlowValidationIssue("INVALID_PORT", "Unsupported connector port: ${edge.fromPort}", edge.fromNodeId)
            }
        }
        if (flow.connections.groupBy { it.fromNodeId to it.fromPort }.any { it.value.size > 1 }) {
            issues += FlowValidationIssue("PORT_FANOUT", "Each output port may connect to only one block.")
        }
        flow.nodes.filter { it.type == AutomationBlockType.OPAQUE_IMPORTED }.forEach { node ->
            issues += FlowValidationIssue(
                "OPAQUE_BLOCK_UNEXECUTABLE",
                "Imported block '${node.title}' has no verified native implementation and must remain non-executable.",
                node.id
            )
        }
        val triggerNodes = flow.nodes.filter { it.type.family == "TRIGGER" }
        if (triggerNodes.isEmpty()) {
            issues += FlowValidationIssue("NO_TRIGGER", "Add at least one trigger block.")
        } else if (triggerNodes.size > 1) {
            issues += FlowValidationIssue("MULTIPLE_TRIGGERS", "A flow must have exactly one entry trigger.")
        }
        val entry = triggerNodes.firstOrNull()
        if (entry != null) {
            if (flow.connections.none { it.fromNodeId == entry.id && it.fromPort == "NEXT" }) {
                issues += FlowValidationIssue("TRIGGER_OUTPUT_MISSING", "The entry trigger must connect to the first flow block.", entry.id)
            }
            // Every block must be reachable from the entry trigger; otherwise it is dead graph data.
            val adjacency = flow.connections.groupBy { it.fromNodeId }.mapValues { (_, edges) -> edges.map { it.toNodeId } }
            val reachable = mutableSetOf<String>()
            val pending = ArrayDeque<String>()
            pending.add(entry.id)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                if (reachable.add(current)) adjacency[current].orEmpty().forEach(pending::addLast)
            }
            val unreachableCount = flow.nodes.count { it.id !in reachable }
            if (unreachableCount > 0) {
                issues += FlowValidationIssue("UNREACHABLE_BLOCKS", "$unreachableCount block(s) cannot be reached from the entry trigger.")
            }
        }
        flow.nodes.filter { it.type == AutomationBlockType.LOOP }.forEach { node ->
            val limit = node.config["maxIterations"]?.toIntOrNull() ?: 0
            if (limit !in 1..100) issues += FlowValidationIssue(
                "UNBOUNDED_LOOP", "Loops must declare a maximum of 1–100 iterations.", node.id
            )
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if (!ports.containsAll(setOf("NEXT", "ERROR"))) {
                issues += FlowValidationIssue("LOOP_OUTPUT_MISSING", "Loop blocks require NEXT and ERROR connections.", node.id)
            }
        }
        flow.nodes.filter { it.type == AutomationBlockType.SHELL_COMMAND }.forEach { node ->
            if (node.config["command"].isNullOrBlank()) {
                issues += FlowValidationIssue("EMPTY_SHELL_COMMAND", "Shell command block needs a command.", node.id)
            } else if (ShellCommandPolicy.validate(node.config["command"].orEmpty()) == null) {
                issues += FlowValidationIssue("SHELL_COMMAND_NOT_ALLOWED", "Command is not in the approved read-only allow-list.", node.id)
            }
        }
        flow.nodes.filter { it.type == AutomationBlockType.BRANCH || it.type == AutomationBlockType.CONDITION }.forEach { node ->
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if (!ports.containsAll(setOf("YES", "NO"))) {
                issues += FlowValidationIssue("BRANCH_OUTPUT_MISSING", "Branch blocks require both YES and NO connections.", node.id)
            }
        }
        return FlowValidationResult(issues.isEmpty(), issues)
    }
}
