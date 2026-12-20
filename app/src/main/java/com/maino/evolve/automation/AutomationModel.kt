package com.maino.evolve.automation

import java.util.UUID

enum class AutomationBlockType(val family: String, val displayName: String) {
    TRIGGER("TRIGGER", "Trigger"),
    WIFI_CONNECTED("TRIGGER", "Wi-Fi connected"),
    WIFI_DISCONNECTED("TRIGGER", "Wi-Fi disconnected"),
    NETWORK_AVAILABLE("TRIGGER", "Network available"),
    NETWORK_LOST("TRIGGER", "Network lost"),
    NETWORK_VALIDATED("TRIGGER", "Internet access validated"),
    NETWORK_UNVALIDATED("TRIGGER", "Internet access lost"),
    BATTERY_CHANGED("TRIGGER", "Battery changed"),
    POWER_CONNECTED("TRIGGER", "Power connected"),
    POWER_DISCONNECTED("TRIGGER", "Power disconnected"),
    SCREEN_STATE("TRIGGER", "Screen state"),
    TIME_OF_DAY("TRIGGER", "Time of day"),
    APP_FOREGROUND("TRIGGER", "App foreground"),
    SIGNIFICANT_MOTION("TRIGGER", "Significant motion"),
    DEVICE_PICKUP("TRIGGER", "Device pickup"),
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
    ARRAY_ADD("ACTION", "Add array element"),
    ARRAY_REMOVE("ACTION", "Remove array element"),
    ARRAY_SET("ACTION", "Set array element"),
    DICTIONARY_PUT("ACTION", "Put dictionary entry"),
    DICTIONARY_REMOVE("ACTION", "Remove dictionary entry"),
    LOG_EVENT("ACTION", "Log event"),
    SHOW_NOTIFICATION("ACTION", "Show notification"),
    OPEN_APP("ACTION", "Open app"),
    OPEN_URL("ACTION", "Open web address"),
    DIAL_NUMBER("ACTION", "Open phone dialer"),
    SHARE_TEXT("ACTION", "Share text"),
    SET_VOLUME("ACTION", "Set media volume"),
    VIBRATE("ACTION", "Vibrate device"),
    SET_SCREEN_BRIGHTNESS("ACTION", "Set screen brightness"),
    APP_KILL("ACTION", "Stop app"),
    SET_WIFI_STATE("ACTION", "Set Wi-Fi state"),
    SHOW_TOAST("ACTION", "Show toast"),
    SET_BLUETOOTH_STATE("ACTION", "Set Bluetooth state"),
    SET_AIRPLANE_MODE_STATE("ACTION", "Set airplane mode state"),
    UI_TAP_NODE("ACTION", "Tap UI element"),
    UI_SET_TEXT("ACTION", "Set UI text"),
    UI_SET_CHECKED("ACTION", "Set UI checked state"),
    UI_SCROLL("ACTION", "Scroll UI element"),
    UI_GLOBAL_ACTION("ACTION", "Android UI global action"),
    HTTP_REQUEST("ACTION", "HTTP request"),
    SHELL_COMMAND("PRIVILEGED", "Shizuku shell command"),
    BRANCH("CONTROL", "If / else"),
    LOOP("CONTROL", "Loop (bounded)"),
    FOR_EACH("CONTROL", "For each"),
    SUBROUTINE("CONTROL", "Subroutine"),
    FORK("CONTROL", "Fork"),
    FIBER_STOP("ACTION", "Stop another fiber"),
    DELAY_UNTIL("CONTROL", "Wait until"),
    LABEL("CONTROL", "Label"),
    END("CONTROL", "End"),
    OPAQUE_IMPORTED("IMPORT", "Unparsed imported block")
}

data class AutomationNode(
    val id: String = UUID.randomUUID().toString(),
    val type: AutomationBlockType,
    val title: String = type.displayName,
    val config: Map<String, String> = emptyMap()
)

data class AutomationConnection(
    val fromNodeId: String,
    val fromPort: String = "NEXT",
    val toNodeId: String,
    /** Original connector label from an imported graph, retained as opaque metadata. */
    val sourceBranch: String? = null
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
    /** Exact original imported file, retained for lossless export and future decoder upgrades. */
    val sourcePayloadBase64: String? = null
)

data class FlowValidationIssue(val code: String, val message: String, val nodeId: String? = null)

data class FlowValidationResult(val valid: Boolean, val issues: List<FlowValidationIssue>)
