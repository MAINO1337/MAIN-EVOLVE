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
            if ((edge.sourceBranch?.length ?: 0) > 128) {
                issues += FlowValidationIssue("SOURCE_BRANCH_TOO_LONG", "Imported source connector metadata exceeds 128 characters.", edge.fromNodeId)
            }
        }
        if (flow.connections.groupBy { it.fromNodeId to it.fromPort }.any { it.value.size > 1 }) {
            issues += FlowValidationIssue("PORT_FANOUT", "Each output port may connect to only one block.")
        }
        val triggerCount = flow.nodes.count { it.type.family == "TRIGGER" }
        if (triggerCount == 0) {
            issues += FlowValidationIssue("NO_TRIGGER", "Add at least one trigger block.")
        }

        val networkTriggerTypes = setOf(
            AutomationBlockType.NETWORK_AVAILABLE,
            AutomationBlockType.NETWORK_LOST,
            AutomationBlockType.NETWORK_VALIDATED,
            AutomationBlockType.NETWORK_UNVALIDATED
        )
        flow.nodes.filter { it.type in networkTriggerTypes }.forEach { node ->
            listOf("wifi", "validated", "metered").forEach { key ->
                node.config[key]?.let { configured ->
                    if (configured.toBooleanStrictOrNull() == null) {
                        issues += FlowValidationIssue(
                            "NETWORK_TRIGGER_FILTER_INVALID",
                            "Network $key filter must be true or false when specified.",
                            node.id
                        )
                    }
                }
            }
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

        val uiTargetTypes = setOf(
            AutomationBlockType.UI_TAP_NODE,
            AutomationBlockType.UI_SET_TEXT,
            AutomationBlockType.UI_SET_CHECKED,
            AutomationBlockType.UI_SCROLL
        )
        val uiActionTypes = uiTargetTypes + AutomationBlockType.UI_GLOBAL_ACTION
        val allowedTextModes = setOf("EXACT", "CONTAINS", "STARTS_WITH")
        val allowedScrollDirections = setOf("UP", "DOWN", "LEFT", "RIGHT")
        val allowedGlobalActions = setOf("BACK", "HOME", "RECENTS", "DISMISS_NOTIFICATION_SHADE", "IME_ENTER")
        flow.nodes.filter { it.type in uiActionTypes }.forEach { node ->
            val packageName = node.config["packageName"].orEmpty()
            val packageExpression = packageName.startsWith("=") && packageName.length > 1
            if (packageName.length > 1_024) {
                issues += FlowValidationIssue("UI_ACTION_PACKAGE_TOO_LONG", "Target package configuration must not exceed 1024 characters.", node.id)
            }
            if (node.type != AutomationBlockType.UI_GLOBAL_ACTION && !packageExpression &&
                !isValidAndroidPackageName(packageName)
            ) {
                issues += FlowValidationIssue("UI_ACTION_PACKAGE_INVALID", "UI action requires a valid target package name.", node.id)
            }
            if (node.type in uiTargetTypes) {
                val selectors = listOf("resourceId", "text", "contentDescription", "className")
                if (selectors.none { !node.config[it].isNullOrBlank() }) {
                    issues += FlowValidationIssue("UI_ACTION_SELECTOR_MISSING", "UI action needs a resource ID, text, content description or class name selector.", node.id)
                }
                if (selectors.any { node.config[it].orEmpty().length > 1_024 }) {
                    issues += FlowValidationIssue("UI_ACTION_SELECTOR_TOO_LONG", "UI selector fields must not exceed 1024 characters.", node.id)
                }
                val occurrence = node.config["occurrence"]
                if (!occurrence.isNullOrBlank() && (occurrence.toIntOrNull() ?: -1) < 0) {
                    issues += FlowValidationIssue("UI_ACTION_OCCURRENCE_INVALID", "Selector occurrence must be a zero-based non-negative integer.", node.id)
                }
                val textMode = node.config["textMode"].orEmpty()
                if (textMode.isNotBlank() && textMode.uppercase() !in allowedTextModes) {
                    issues += FlowValidationIssue("UI_ACTION_TEXT_MODE_INVALID", "Text matching mode must be EXACT, CONTAINS or STARTS_WITH.", node.id)
                }
                val descriptionMode = node.config["contentDescriptionMode"].orEmpty()
                if (descriptionMode.isNotBlank() && descriptionMode.uppercase() !in allowedTextModes) {
                    issues += FlowValidationIssue("UI_ACTION_DESCRIPTION_MODE_INVALID", "Content-description matching mode must be EXACT, CONTAINS or STARTS_WITH.", node.id)
                }
                val clickableAncestor = node.config["allowClickableAncestor"]
                if (!clickableAncestor.isNullOrBlank() && clickableAncestor.toBooleanStrictOrNull() == null) {
                    issues += FlowValidationIssue("UI_ACTION_ANCESTOR_FLAG_INVALID", "allowClickableAncestor must be true or false.", node.id)
                }
            }
            when (node.type) {
                AutomationBlockType.UI_SET_TEXT -> {
                    if (!node.config.containsKey("value")) {
                        issues += FlowValidationIssue("UI_ACTION_TEXT_VALUE_MISSING", "Set UI text requires a value field; an empty value is allowed.", node.id)
                    } else if (node.config["value"].orEmpty().length > 4_096) {
                        issues += FlowValidationIssue("UI_ACTION_TEXT_VALUE_TOO_LONG", "Set UI text values must not exceed 4096 characters.", node.id)
                    }
                }
                AutomationBlockType.UI_SET_CHECKED -> if (node.config["checked"]?.toBooleanStrictOrNull() == null) {
                    issues += FlowValidationIssue("UI_ACTION_CHECKED_INVALID", "Set checked state requires checked=true or checked=false.", node.id)
                }
                AutomationBlockType.UI_SCROLL -> if (node.config["direction"]?.uppercase() !in allowedScrollDirections) {
                    issues += FlowValidationIssue("UI_ACTION_SCROLL_DIRECTION_INVALID", "Scroll direction must be UP, DOWN, LEFT or RIGHT.", node.id)
                }
                AutomationBlockType.UI_GLOBAL_ACTION -> if (node.config["action"]?.uppercase() !in allowedGlobalActions) {
                    issues += FlowValidationIssue("UI_ACTION_GLOBAL_ACTION_INVALID", "Global action must be BACK, HOME, RECENTS, DISMISS_NOTIFICATION_SHADE or IME_ENTER.", node.id)
                }
                else -> Unit
            }
        }

        // Every block must be reachable from the entry trigger; otherwise it is dead graph data.
        val entries = flow.nodes.filter { it.type.family == "TRIGGER" }
        if (entries.isNotEmpty() && flow.nodes.isNotEmpty()) {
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
            entries.forEach { pending.add(it.id) }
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


private fun isValidAndroidPackageName(value: String): Boolean {
    if (value.isBlank() || value.length > 255 || value.any { it.isWhitespace() }) return false
    val segments = value.split('.')
    return segments.size >= 2 && segments.all { segment ->
        segment.isNotEmpty() &&
            segment.first().isLetter() &&
            segment.drop(1).all { it.isLetterOrDigit() || it == '_' }
    }
}
