package com.maino.evolve.automation

import com.maino.evolve.terminal.ShellCommandPolicy

class AutomationFlowValidator {
    fun validate(flow: AutomationFlow, requireOnceStamp: Boolean = true): FlowValidationResult {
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
            if (edge.fromPort !in setOf("NEXT", "YES", "NO", "ERROR", "DO", "OK", "NEW")) {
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

        val allowedRepeatModes = setOf("DAILY", "WEEKDAYS", "WEEKENDS", "CUSTOM", "ONCE")
        val allowedDayIds = setOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        flow.nodes.filter { it.type == AutomationBlockType.TIME_OF_DAY }.forEach { node ->
            val timeParts = node.config["time"].orEmpty().split(":")
            val hour = timeParts.getOrNull(0)?.toIntOrNull()
            val minute = timeParts.getOrNull(1)?.toIntOrNull()
            val validTime = timeParts.size == 2 &&
                hour?.let { it in 0..23 } == true &&
                minute?.let { it in 0..59 } == true
            if (!validTime) {
                issues += FlowValidationIssue("TIME_TRIGGER_TIME_INVALID", "Time-of-day trigger requires a valid HH:mm time.", node.id)
            }
            val repeatMode = (node.config["repeat"] ?: "DAILY").uppercase()
            if (repeatMode !in allowedRepeatModes) {
                issues += FlowValidationIssue("TIME_TRIGGER_REPEAT_INVALID", "Repeat must be DAILY, WEEKDAYS, WEEKENDS, CUSTOM or ONCE.", node.id)
            }
            if (repeatMode == "CUSTOM") {
                val days = node.config["days"].orEmpty().split(",").map { it.trim().uppercase() }.filter(String::isNotEmpty)
                if (days.isEmpty() || days.any { it !in allowedDayIds } || days.distinct().size != days.size) {
                    issues += FlowValidationIssue("TIME_TRIGGER_CUSTOM_DAYS_INVALID", "Custom repeat needs unique day IDs from MON,TUE,WED,THU,FRI,SAT,SUN.", node.id)
                }
            }
            if (requireOnceStamp && repeatMode == "ONCE" && (node.config["once_at"]?.toLongOrNull() ?: 0L) <= 0L) {
                issues += FlowValidationIssue("TIME_TRIGGER_ONCE_TIMESTAMP_MISSING", "One-time triggers must be stamped when the user approves the workflow.", node.id)
            }
        }

        // Every block must be reachable from the entry trigger; otherwise it is dead graph data.
        val entry = flow.nodes.firstOrNull { it.type.family == "TRIGGER" }
        if (entry != null && flow.nodes.isNotEmpty()) {
            flow.nodes.filter { it.type == AutomationBlockType.SUBROUTINE || it.type == AutomationBlockType.FORK }.forEach { node ->
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if (!ports.containsAll(setOf("NEW", "OK"))) {
                issues += FlowValidationIssue(
                    "FIBER_OUTPUT_MISSING",
                    "${node.type.displayName} blocks require both NEW and OK connections.",
                    node.id
                )
            }
        }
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
        flow.nodes.filter { it.type == AutomationBlockType.FORK }.forEach { node ->
            val configured = node.config["stopWithParent"]
            if (configured != null && configured.toBooleanStrictOrNull() == null) {
                issues += FlowValidationIssue(
                    "FORK_STOP_POLICY_INVALID",
                    "Fork stopWithParent must be true or false.",
                    node.id
                )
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
        val adjacency = flow.connections.groupBy { it.fromNodeId }.mapValues { (_, edges) -> edges.map { it.toNodeId } }
        flow.nodes.filter { it.type == AutomationBlockType.FOR_EACH }.forEach { node ->
            if (node.config["container"].isNullOrBlank()) {
                issues += FlowValidationIssue("EMPTY_FOR_EACH_CONTAINER", "For Each blocks need a container expression.", node.id)
            }
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if ("DO" !in ports) {
                issues += FlowValidationIssue("FOR_EACH_OUTPUT_MISSING", "For Each blocks require a DO connection.", node.id)
            }
            val doTarget = flow.connections.firstOrNull { it.fromNodeId == node.id && it.fromPort == "DO" }?.toNodeId
            if (doTarget != null) {
                val visited = mutableSetOf<String>()
                val pending = ArrayDeque<String>()
                var returnsToInput = false
                pending.add(doTarget)
                while (pending.isNotEmpty()) {
                    val current = pending.removeFirst()
                    if (current == node.id) {
                        returnsToInput = true
                        break
                    }
                    if (visited.add(current)) adjacency[current].orEmpty().forEach(pending::addLast)
                }
                if (!returnsToInput) {
                    issues += FlowValidationIssue("FOR_EACH_DO_NOT_RETURN", "The For Each DO path must loop back to the same For Each block.", node.id)
                }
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
