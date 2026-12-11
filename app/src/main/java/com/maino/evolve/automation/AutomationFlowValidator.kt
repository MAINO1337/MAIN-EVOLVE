package com.maino.evolve.automation

import com.maino.evolve.terminal.ShellCommandPolicy
import java.util.ArrayDeque

class AutomationFlowValidator {
    fun validate(flow: AutomationFlow): FlowValidationResult {
        val issues = mutableListOf<FlowValidationIssue>()
        if (flow.name.isBlank()) issues += FlowValidationIssue("NAME_EMPTY", "Flow name cannot be empty.")
        if (flow.nodes.isEmpty()) issues += FlowValidationIssue("NO_BLOCKS", "Add at least one block.")
        if (flow.nodes.size > 250) issues += FlowValidationIssue("TOO_MANY_BLOCKS", "A flow is limited to 250 blocks.")

        val ids = flow.nodes.map { it.id }
        val uniqueIds = ids.size == ids.distinct().size
        if (!uniqueIds) issues += FlowValidationIssue("DUPLICATE_IDS", "Block IDs must be unique.")
        val nodesById = flow.nodes.associateBy { it.id }
        val idSet = nodesById.keys

        flow.connections.forEach { edge ->
            val source = nodesById[edge.fromNodeId]
            if (source == null || edge.toNodeId !in idSet) {
                issues += FlowValidationIssue("DANGLING_EDGE", "A connection references a missing block.", edge.fromNodeId)
            }
            if (source != null && edge.fromPort !in allowedPorts(source.type)) {
                issues += FlowValidationIssue(
                    "INVALID_PORT",
                    "${source.type.displayName} does not provide the ${edge.fromPort} output.",
                    edge.fromNodeId
                )
            }
            if (edge.fromNodeId == edge.toNodeId && source != null) {
                issues += FlowValidationIssue("SELF_CONNECTION", "A block cannot connect directly to itself.", edge.fromNodeId)
            }
        }

        if (flow.connections.distinct().size != flow.connections.size) {
            issues += FlowValidationIssue("DUPLICATE_EDGE", "The same connection is defined more than once.")
        }
        if (flow.connections.groupBy { it.fromNodeId to it.fromPort }.any { it.value.size > 1 }) {
            issues += FlowValidationIssue("PORT_FANOUT", "Each output port may connect to only one block.")
        }

        val triggers = flow.nodes.filter { it.type.family == "TRIGGER" }
        if (triggers.isEmpty()) {
            issues += FlowValidationIssue("NO_TRIGGER", "Add at least one trigger block.")
        }

        flow.nodes.filter { it.type == AutomationBlockType.LOOP }.forEach { node ->
            val limit = node.config["maxIterations"]?.toIntOrNull() ?: 0
            if (limit !in 1..100) issues += FlowValidationIssue(
                "UNBOUNDED_LOOP", "Loops must declare a maximum of 1–100 iterations.", node.id
            )
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if (!ports.containsAll(setOf("NEXT", "ERROR"))) {
                issues += FlowValidationIssue(
                    "LOOP_OUTPUT_MISSING",
                    "Loop blocks require both NEXT (repeat body) and ERROR (exit) connections.",
                    node.id
                )
            }
        }

        flow.nodes.forEach { node ->
            fun required(key: String, code: String, label: String) {
                if (node.config[key].isNullOrBlank()) {
                    issues += FlowValidationIssue(code, "${label} is required.", node.id)
                }
            }
            when (node.type) {
                AutomationBlockType.BRANCH, AutomationBlockType.CONDITION ->
                    required("expression", "CONDITION_EXPRESSION_REQUIRED", "Condition expression")
                AutomationBlockType.CHECK_WIFI_SSID -> required("ssid", "SSID_REQUIRED", "Wi-Fi name")
                AutomationBlockType.CHECK_TIME_RANGE,
                AutomationBlockType.TIME_OF_DAY -> required("time", "TIME_VALUE_REQUIRED", "Time or time range")
                AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.NOTIFICATION_RECEIVED,
                AutomationBlockType.OPEN_APP -> {
                    required("packageName", "APP_PACKAGE_REQUIRED", "App package name")
                    val packageName = node.config["packageName"].orEmpty()
                    if (packageName.isNotBlank() &&
                        !Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+").matches(packageName)
                    ) {
                        issues += FlowValidationIssue(
                            "APP_PACKAGE_INVALID", "App package name must be a fully qualified Android package.", node.id
                        )
                    }
                }
                AutomationBlockType.SET_VARIABLE -> {
                    required("name", "VARIABLE_NAME_REQUIRED", "Variable name")
                    val variableName = node.config["name"].orEmpty()
                    if (variableName.isNotBlank() && !Regex("[A-Za-z_][A-Za-z0-9_]{0,63}").matches(variableName)) {
                        issues += FlowValidationIssue(
                            "VARIABLE_NAME_INVALID", "Variable names must start with a letter or underscore and contain only letters, digits, or underscores (maximum 64 characters).",
                            node.id
                        )
                    }
                }
                AutomationBlockType.SHOW_NOTIFICATION -> required("message", "NOTIFICATION_MESSAGE_REQUIRED", "Notification message")
                AutomationBlockType.HTTP_REQUEST -> {
                    val url = node.config["url"].orEmpty().trim()
                    val validHttpUrl = runCatching {
                        val uri = java.net.URI(url)
                        (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
                    }.getOrDefault(false)
                    if (!validHttpUrl) {
                        issues += FlowValidationIssue(
                            "HTTP_URL_INVALID", "HTTP request needs an absolute http:// or https:// URL.", node.id
                        )
                    }
                }
                AutomationBlockType.WAIT -> {
                    val duration = node.config["durationMs"]?.toLongOrNull()
                    if (duration == null || duration !in 1L..86_400_000L) {
                        issues += FlowValidationIssue(
                            "WAIT_DURATION_INVALID", "Wait duration must be between 1 ms and 24 hours.", node.id
                        )
                    }
                }
                AutomationBlockType.CHECK_BATTERY -> {
                    val configured = node.config["thresholdPercent"]
                    val threshold = configured?.toIntOrNull()
                    if (!configured.isNullOrBlank() && (threshold == null || threshold !in 0..100)) {
                        issues += FlowValidationIssue(
                            "BATTERY_THRESHOLD_INVALID", "Battery threshold must be between 0 and 100 percent.", node.id
                        )
                    }
                }
                else -> Unit
            }
        }

        flow.nodes.filter { it.type == AutomationBlockType.SHELL_COMMAND }.forEach { node ->
            if (node.config["command"].isNullOrBlank()) {
                issues += FlowValidationIssue("EMPTY_SHELL_COMMAND", "Shell command block needs a command.", node.id)
            } else if (ShellCommandPolicy.validate(node.config["command"].orEmpty()) == null) {
                issues += FlowValidationIssue(
                    "SHELL_COMMAND_NOT_ALLOWED",
                    "Command is not in the approved read-only allow-list.",
                    node.id
                )
            }
        }

        flow.nodes.filter {
            it.type == AutomationBlockType.BRANCH || it.type == AutomationBlockType.CONDITION ||
                it.type == AutomationBlockType.CHECK_NETWORK || it.type == AutomationBlockType.CHECK_BATTERY ||
                it.type == AutomationBlockType.CHECK_CHARGING || it.type == AutomationBlockType.CHECK_WIFI_SSID ||
                it.type == AutomationBlockType.CHECK_TIME_RANGE
        }.forEach { node ->
            val ports = flow.connections.filter { it.fromNodeId == node.id }.map { it.fromPort }.toSet()
            if (!ports.containsAll(setOf("YES", "NO"))) {
                issues += FlowValidationIssue(
                    "BRANCH_OUTPUT_MISSING",
                    "Branch and condition blocks require both YES and NO connections.",
                    node.id
                )
            }
        }

        // Every saved block must be reachable from at least one trigger.
        // Skip this diagnostic when IDs or edge endpoints are malformed to avoid misleading cascades.
        if (uniqueIds && triggers.isNotEmpty() &&
            flow.connections.all { it.fromNodeId in idSet && it.toNodeId in idSet }
        ) {
            val reachable = mutableSetOf<String>()
            val queue = ArrayDeque<String>()
            triggers.forEach { if (reachable.add(it.id)) queue.addLast(it.id) }
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                flow.connections.asSequence()
                    .filter { it.fromNodeId == current }
                    .forEach { edge -> if (reachable.add(edge.toNodeId)) queue.addLast(edge.toNodeId) }
            }
            flow.nodes.filter { it.id !in reachable }.forEach { node ->
                issues += FlowValidationIssue(
                    "UNREACHABLE_BLOCK",
                    "This block cannot be reached from a trigger. Connect it or remove it.",
                    node.id
                )
            }
        }

        return FlowValidationResult(issues.isEmpty(), issues)
    }

    private fun allowedPorts(type: AutomationBlockType): Set<String> = when (type) {
        AutomationBlockType.BRANCH,
        AutomationBlockType.CONDITION,
        AutomationBlockType.CHECK_NETWORK,
        AutomationBlockType.CHECK_BATTERY,
        AutomationBlockType.CHECK_CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID,
        AutomationBlockType.CHECK_TIME_RANGE -> setOf("NEXT", "YES", "NO")
        AutomationBlockType.LOOP -> setOf("NEXT", "ERROR")
        AutomationBlockType.END -> emptySet()
        else -> setOf("NEXT")
    }
}
