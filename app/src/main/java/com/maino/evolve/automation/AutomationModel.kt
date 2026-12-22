package com.maino.evolve.automation

import java.util.UUID

enum class AutomationBlockType(val family: String, val displayName: String) {
    TRIGGER("TRIGGER", "Trigger"),
    WIFI_CONNECTED("TRIGGER", "Wi-Fi connected"),
    WIFI_DISCONNECTED("TRIGGER", "Wi-Fi disconnected"),
    BATTERY_CHANGED("TRIGGER", "Battery changed"),
    POWER_CONNECTED("TRIGGER", "Power connected"),
    SCREEN_STATE("TRIGGER", "Screen state"),
    TIME_OF_DAY("TRIGGER", "Time of day"),
    APP_FOREGROUND("TRIGGER", "App foreground"),
    NOTIFICATION_RECEIVED("TRIGGER", "Notification received"),
    CONDITION("CONDITION", "Condition"),
    CHECK_NETWORK("CONDITION", "Check network"),
    CHECK_BATTERY("CONDITION", "Check battery"),
    CHECK_CHARGING("CONDITION", "Check charging"),
    CHECK_WIFI_SSID("CONDITION", "Check Wi-Fi name"),
    CHECK_TIME_RANGE("CONDITION", "Check time range"),
    ACTION("ACTION", "Action"),
    WAIT("ACTION", "Wait"),
    SET_VARIABLE("ACTION", "Set variable"),
    LOG_EVENT("ACTION", "Log event"),
    SHOW_NOTIFICATION("ACTION", "Show notification"),
    OPEN_APP("ACTION", "Open app"),
    HTTP_REQUEST("ACTION", "HTTP request"),
    SHELL_COMMAND("PRIVILEGED", "Shizuku shell command"),
    BRANCH("CONTROL", "If / else"),
    LOOP("CONTROL", "Loop (bounded)"),
    DELAY_UNTIL("CONTROL", "Wait until"),
    END("CONTROL", "End"),
    OPAQUE_IMPORTED("IMPORT", "Unparsed imported block")
}

data class AutomationNode(
    val id: String = UUID.randomUUID().toString(),
    val type: AutomationBlockType,
    val title: String = type.displayName,
    val config: Map<String, String> = emptyMap(),
    /** Original node JSON retained so unknown fields and typed config values survive round trips. */
    val sourceJson: String? = null,
    /** Original config JSON retained when the normalized string map has not been edited. */
    val sourceConfigJson: String? = null
)

data class AutomationConnection(
    val fromNodeId: String,
    val fromPort: String = "NEXT",
    val toNodeId: String,
    /** Preserves connector metadata not yet understood by the native editor. */
    val sourceJson: String? = null
)

data class AutomationFlow(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val nodes: List<AutomationNode>,
    val connections: List<AutomationConnection> = emptyList(),
    val variables: Map<String, String> = emptyMap(),
    val constraints: List<String> = emptyList(),
    val sourceFormat: String = "MAINO_FLOW_V1",
    val sourceVersion: String = "1",
    /** Unknown root properties are retained as JSON values, not flattened strings. */
    val sourceExtensions: Map<String, String> = emptyMap(),
    /** Preserve typed variable values and unknown constraint entries when unchanged. */
    val sourceVariablesJson: String? = null,
    val sourceConstraintsJson: String? = null
)

data class FlowValidationIssue(val code: String, val message: String, val nodeId: String? = null)

data class FlowValidationResult(val valid: Boolean, val issues: List<FlowValidationIssue>)
