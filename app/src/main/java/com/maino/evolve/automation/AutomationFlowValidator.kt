package com.maino.evolve.automation

import com.maino.evolve.terminal.ShellCommandPolicy

class AutomationFlowValidator {
    companion object {
        const val MAX_FLOW_NAME_LENGTH = 120
        const val MAX_BLOCK_TITLE_LENGTH = 120
        const val MAX_BLOCK_ID_LENGTH = 128
        const val MAX_CONFIG_ENTRIES = 50
        const val MAX_CONFIG_KEY_LENGTH = 80
        const val MAX_CONFIG_VALUE_LENGTH = 2000
        const val MAX_VARIABLES = 100
        const val MAX_CONSTRAINTS = 100
        const val MAX_CONSTRAINT_VALUE_LENGTH = 500
    }

    fun validate(flow: AutomationFlow): FlowValidationResult {
        val issues = mutableListOf<FlowValidationIssue>()
        if (flow.name.isBlank()) issues += FlowValidationIssue("NAME_EMPTY", "Flow name cannot be empty.")
        if (flow.name.length > MAX_FLOW_NAME_LENGTH) {
            issues += FlowValidationIssue("NAME_TOO_LONG", "Flow names are limited to 120 characters.")
        }
        if (flow.variables.size > MAX_VARIABLES) {
            issues += FlowValidationIssue("TOO_MANY_VARIABLES", "A flow is limited to 100 variables.")
        }
        if (flow.constraints.size > MAX_CONSTRAINTS) {
            issues += FlowValidationIssue("TOO_MANY_CONSTRAINTS", "A flow is limited to 100 constraints.")
        }
        flow.variables.forEach { (key, value) ->
            if (key.isBlank() || key.length > MAX_CONFIG_KEY_LENGTH || value.length > MAX_CONFIG_VALUE_LENGTH) {
                issues += FlowValidationIssue("INVALID_VARIABLE", "Variable names and values must be non-empty and within the supported size limits.")
            }
        }
        if (flow.constraints.any { it.length > MAX_CONSTRAINT_VALUE_LENGTH }) {
            issues += FlowValidationIssue("CONSTRAINT_TOO_LONG", "Constraints are limited to 500 characters each.")
        }

        if (flow.nodes.isEmpty()) issues += FlowValidationIssue("NO_BLOCKS", "Add at least one block.")
        if (flow.nodes.size > 250) issues += FlowValidationIssue("TOO_MANY_BLOCKS", "A flow is limited to 250 blocks.")
        if (flow.connections.size > 750) issues += FlowValidationIssue("TOO_MANY_CONNECTIONS", "A flow is limited to 750 connections.")
        if (flow.nodes.any { it.id.isBlank() }) issues += FlowValidationIssue("EMPTY_BLOCK_ID", "Every block must have a non-empty ID.")
        flow.nodes.forEach { node ->
            if (node.id.length > MAX_BLOCK_ID_LENGTH) {
                issues += FlowValidationIssue("BLOCK_ID_TOO_LONG", "Block IDs are limited to 128 characters.", node.id.take(MAX_BLOCK_ID_LENGTH))
            }
            if (node.title.length > MAX_BLOCK_TITLE_LENGTH) {
                issues += FlowValidationIssue("BLOCK_TITLE_TOO_LONG", "Block titles are limited to 120 characters.", node.id)
            }
            if (node.config.size > MAX_CONFIG_ENTRIES) {
                issues += FlowValidationIssue("TOO_MANY_CONFIG_ENTRIES", "A block is limited to 50 configuration entries.", node.id)
            }
            if (node.config.any { (key, value) ->
                    key.isBlank() || key.length > MAX_CONFIG_KEY_LENGTH || value.length > MAX_CONFIG_VALUE_LENGTH
                }) {
                issues += FlowValidationIssue("INVALID_BLOCK_CONFIG", "Block configuration keys and values exceed supported limits.", node.id)
            }
        }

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
        val triggerCount = flow.nodes.count { it.type.family == "TRIGGER" }
        if (triggerCount == 0) {
            issues += FlowValidationIssue("NO_TRIGGER", "Add at least one trigger block.")
        } else if (triggerCount > 1) {
            issues += FlowValidationIssue("MULTIPLE_TRIGGERS", "A flow must have exactly one entry trigger.")
        }

        // Every block must be reachable from the entry trigger; otherwise it is dead graph data.
        val entry = flow.nodes.firstOrNull { it.type.family == "TRIGGER" }
        if (entry != null && flow.nodes.isNotEmpty()) {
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
