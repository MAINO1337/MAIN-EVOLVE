package com.maino.evolve.automation

import com.maino.evolve.terminal.ShellCommandPolicy

class AutomationFlowValidator {
    fun validate(flow: AutomationFlow): FlowValidationResult {
        val issues = mutableListOf<FlowValidationIssue>()
        if (flow.name.isBlank()) issues += FlowValidationIssue("NAME_EMPTY", "Flow name cannot be empty.")
        if (flow.nodes.isEmpty()) issues += FlowValidationIssue("NO_BLOCKS", "Add at least one block.")
        if (flow.nodes.size > 250) issues += FlowValidationIssue("TOO_MANY_BLOCKS", "A flow is limited to 250 blocks.")
        if (flow.connections.size > 750) issues += FlowValidationIssue("TOO_MANY_CONNECTIONS", "A flow is limited to 750 connections.")
        if (flow.variables.size > 250) issues += FlowValidationIssue("TOO_MANY_VARIABLES", "A flow is limited to 250 variables.")
        flow.variables.keys.forEach { key ->
            if (!SafeConditionExpression.isValidVariableName(key) || key.length > 128) {
                issues += FlowValidationIssue("FLOW_VARIABLE_NAME_INVALID", "Flow variable names must contain 1–128 characters.")
            } else if (key in SafeConditionExpression.builtInVariableNames) {
                issues += FlowValidationIssue("RESERVED_VARIABLE_NAME", "Flow variable '$key' is reserved for virtual device state.")
            }
        }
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
        val outgoing = flow.connections.groupBy { it.fromNodeId }
        if (flow.connections.groupBy { it.fromNodeId to it.fromPort }.any { it.value.size > 1 }) {
            issues += FlowValidationIssue("PORT_FANOUT", "Each output port may connect to only one block.")
        }
        val entries = flow.nodes.filter { it.type.family == "TRIGGER" }
        if (entries.isEmpty()) issues += FlowValidationIssue("NO_TRIGGER", "Add at least one trigger block.")

        // Multi-entry graphs are valid: every trigger is an independent graph root.
        if (entries.isNotEmpty() && flow.nodes.isNotEmpty()) {
            val adjacency = outgoing.mapValues { (_, edges) -> edges.map { it.toNodeId } }
            val reachable = mutableSetOf<String>()
            val pending = ArrayDeque<String>()
            entries.forEach { pending.addLast(it.id) }
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                if (reachable.add(current)) adjacency[current].orEmpty().forEach(pending::addLast)
            }
            val unreachableCount = flow.nodes.count { it.id !in reachable }
            if (unreachableCount > 0) {
                issues += FlowValidationIssue("UNREACHABLE_BLOCKS", "$unreachableCount block(s) cannot be reached from any entry trigger.")
            }
        }

        flow.nodes.forEach { node ->
            val ports = outgoing[node.id].orEmpty().map { it.fromPort }.toSet()
            when (node.type) {
                AutomationBlockType.END, AutomationBlockType.OPAQUE_IMPORTED -> Unit
                AutomationBlockType.LOOP -> {
                    val limit = node.config["maxIterations"]?.toIntOrNull() ?: 0
                    if (limit !in 1..100) issues += FlowValidationIssue(
                        "UNBOUNDED_LOOP", "Loops must declare a maximum of 1–100 iterations.", node.id
                    )
                    if (!ports.containsAll(setOf("NEXT", "ERROR"))) {
                        issues += FlowValidationIssue("LOOP_OUTPUT_MISSING", "Loop blocks require NEXT and ERROR connections.", node.id)
                    }
                }
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> {
                    if (!ports.containsAll(setOf("YES", "NO"))) {
                        issues += FlowValidationIssue("BRANCH_OUTPUT_MISSING", "Branch blocks require both YES and NO connections.", node.id)
                    }
                    val expression = node.config["expression"].orEmpty()
                    if (expression.isBlank()) {
                        issues += FlowValidationIssue("BRANCH_EXPRESSION_EMPTY", "Branch blocks need an expression to evaluate.", node.id)
                    } else {
                        SafeConditionExpression.validateSyntax(expression)?.let { error ->
                            issues += FlowValidationIssue("BRANCH_EXPRESSION_INVALID", "Invalid condition expression: $error", node.id)
                        }
                    }
                }
                AutomationBlockType.CHECK_NETWORK,
                AutomationBlockType.CHECK_BATTERY,
                AutomationBlockType.CHECK_CHARGING,
                AutomationBlockType.CHECK_WIFI_SSID,
                AutomationBlockType.CHECK_TIME_RANGE -> {
                    val hasYesNo = "YES" in ports || "NO" in ports
                    if (hasYesNo && !ports.containsAll(setOf("YES", "NO"))) {
                        issues += FlowValidationIssue("CONDITION_OUTPUT_INCOMPLETE", "Condition blocks must connect both YES and NO, or use NEXT only.", node.id)
                    } else if (!hasYesNo && "NEXT" !in ports) {
                        issues += FlowValidationIssue("OUTPUT_MISSING", "Condition blocks need NEXT or a complete YES/NO pair.", node.id)
                    }
                    when (node.type) {
                        AutomationBlockType.CHECK_BATTERY -> {
                            val raw = node.config["thresholdPercent"]
                            val threshold = raw?.takeIf { it.isNotBlank() }?.toIntOrNull()
                            if (raw != null && raw.isNotBlank() && (threshold == null || threshold !in 0..100)) {
                                issues += FlowValidationIssue("BATTERY_THRESHOLD_INVALID", "Battery threshold must be a whole percentage from 0 to 100.", node.id)
                            }
                        }
                        AutomationBlockType.CHECK_WIFI_SSID -> if (node.config["ssid"].isNullOrBlank()) {
                            issues += FlowValidationIssue("WIFI_SSID_EMPTY", "Wi-Fi condition needs an SSID to compare.", node.id)
                        }
                        AutomationBlockType.CHECK_TIME_RANGE -> if (node.config["time"].isNullOrBlank()) {
                            issues += FlowValidationIssue("TIME_RANGE_EMPTY", "Time-range condition needs a configured range.", node.id)
                        }
                        else -> Unit
                    }
                }
                AutomationBlockType.SHELL_COMMAND -> {
                    if (node.config["command"].isNullOrBlank()) {
                        issues += FlowValidationIssue("EMPTY_SHELL_COMMAND", "Shell command block needs a command.", node.id)
                    } else if (ShellCommandPolicy.validate(node.config["command"].orEmpty()) == null) {
                        issues += FlowValidationIssue("SHELL_COMMAND_NOT_ALLOWED", "Command is not in the approved read-only allow-list.", node.id)
                    }
                    if ("NEXT" !in ports) issues += FlowValidationIssue("OUTPUT_MISSING", "Shell command blocks need a NEXT connection.", node.id)
                }
                AutomationBlockType.SET_VARIABLE -> {
                    val variableName = node.config["name"].orEmpty()
                    if (!SafeConditionExpression.isValidVariableName(variableName) || variableName.length > 128) {
                        issues += FlowValidationIssue("VARIABLE_NAME_INVALID", "Variable name must contain 1–128 characters.", node.id)
                    } else if (variableName in SafeConditionExpression.builtInVariableNames) {
                        issues += FlowValidationIssue("RESERVED_VARIABLE_NAME", "Variable name is reserved for virtual device state.", node.id)
                    }
                    if ("NEXT" !in ports) issues += FlowValidationIssue("OUTPUT_MISSING", "Variable blocks need a NEXT connection.", node.id)
                }
                AutomationBlockType.WAIT -> {
                    val duration = node.config["durationMs"]?.toLongOrNull()
                    if (duration == null || duration !in 1L..86_400_000L) {
                        issues += FlowValidationIssue("WAIT_DURATION_INVALID", "Wait duration must be between 1 ms and 24 hours.", node.id)
                    }
                    if ("NEXT" !in ports) issues += FlowValidationIssue("OUTPUT_MISSING", "Wait blocks need a NEXT connection.", node.id)
                }
                else -> if ("NEXT" !in ports) {
                    issues += FlowValidationIssue("OUTPUT_MISSING", "This block needs a NEXT connection.", node.id)
                }
            }
        }
        return FlowValidationResult(issues.isEmpty(), issues)
    }
}
