package com.maino.evolve.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationFlowSimulator
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.AutomationSimulationResult
import com.maino.evolve.automation.VirtualDeviceState
import com.maino.evolve.data.WorkflowRecord
import kotlinx.coroutines.delay
import com.maino.evolve.ui.graph.KotlinFlowAutomationCanvas
import com.maino.evolve.ui.graph.KotlinFlowGraphAdapter

@Composable
fun AutomationStudio(
    workflows: List<WorkflowRecord>,
    observationEnabled: Boolean,
    liveExecutionEnabled: Boolean,
    onLiveExecutionToggle: (Boolean) -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onSave: (AutomationFlow) -> Unit,
    onApprove: (AutomationFlow) -> Unit,
    onRevoke: (String) -> Unit,
    onRun: (AutomationFlow) -> Unit,
    onSchedule: (AutomationFlow, Long) -> Unit,
    onScheduleDaily: (AutomationFlow, String) -> Unit,
    onImport: () -> Unit,
    onExport: (AutomationFlow) -> Unit,
    onExportMacro: (AutomationFlow) -> Unit,
    onClose: () -> Unit
) {
    var selectedId by remember(workflows) { mutableStateOf(workflows.firstOrNull()?.id) }
    val selectedRecord = workflows.firstOrNull { it.id == selectedId }
    val loadedFlow = remember(selectedRecord?.id, selectedRecord?.steps) {
        selectedRecord?.let { runCatching { AutomationFlowCodec.decode(it.steps) }.getOrNull() }
    }
    var name by remember(selectedRecord?.id) { mutableStateOf(selectedRecord?.name ?: "New automation") }
    var nodes by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(loadedFlow?.nodes ?: listOf(AutomationNode(type = AutomationBlockType.TRIGGER)))
    }
    var edges by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(loadedFlow?.connections ?: emptyList())
    }
    var undoHistory by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(emptyList<Pair<List<AutomationNode>, List<AutomationConnection>>>())
    }
    var redoHistory by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(emptyList<Pair<List<AutomationNode>, List<AutomationConnection>>>())
    }
    var lastHistorySnapshot by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(nodes to edges)
    }
    var applyingHistory by remember(selectedRecord?.id, selectedRecord?.steps) { mutableStateOf(false) }
    LaunchedEffect(nodes, edges) {
        if (applyingHistory) {
            applyingHistory = false
            lastHistorySnapshot = nodes to edges
            return@LaunchedEffect
        }
        delay(350)
        val snapshot = nodes to edges
        if (snapshot != lastHistorySnapshot) {
            undoHistory = (undoHistory + lastHistorySnapshot).takeLast(50)
            redoHistory = emptyList()
            lastHistorySnapshot = snapshot
        }
    }
    fun undoGraphChange() {
        val previous = undoHistory.lastOrNull() ?: return
        redoHistory = (redoHistory + (nodes to edges)).takeLast(50)
        undoHistory = undoHistory.dropLast(1)
        applyingHistory = true
        lastHistorySnapshot = previous
        nodes = previous.first
        edges = previous.second
    }
    fun redoGraphChange() {
        val next = redoHistory.lastOrNull() ?: return
        undoHistory = (undoHistory + (nodes to edges)).takeLast(50)
        redoHistory = redoHistory.dropLast(1)
        applyingHistory = true
        lastHistorySnapshot = next
        nodes = next.first
        edges = next.second
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var activeConnection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingCanvasConnection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf("FLOW EDITOR READY") }
    var nodeSearch by remember(selectedRecord?.id) { mutableStateOf("") }
    var simulationTrigger by remember { mutableStateOf("MANUAL") }
    var repeatMinutes by remember { mutableStateOf("60") }
    var dailyTime by remember { mutableStateOf("08:00") }
    var simulationResult by remember { mutableStateOf<AutomationSimulationResult?>(null) }
    val validator = remember { AutomationFlowValidator() }
    val simulator = remember { AutomationFlowSimulator() }
    val currentFlow = AutomationFlow(
        id = selectedRecord?.id ?: "draft-" + name.hashCode(),
        name = name,
        nodes = nodes,
        connections = edges,
        sourceFormat = loadedFlow?.sourceFormat ?: "MAINO_FLOW_V1",
        sourceVersion = loadedFlow?.sourceVersion ?: "1",
        sourcePayloadBase64 = loadedFlow?.sourcePayloadBase64
    )
    val validation = validator.validate(currentFlow, requireOnceStamp = false)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("AUTOMATION STUDIO", style = MaterialTheme.typography.titleLarge)
                Text("VISUAL FLOW + MACRO BUILDER", color = Color(0xFF39D5C8), fontSize = 10.sp)
            }
            OutlinedButton(onClick = onClose) { Text("CLOSE") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("LIVE DEVICE EXECUTION", color = Color(0xFF39D5C8), fontSize = 11.sp)
                    Switch(checked = liveExecutionEnabled, onCheckedChange = onLiveExecutionToggle)
                }
                Text(
                    if (liveExecutionEnabled)
                        "ENABLED — only explicitly approved workflows can run. Unsupported or unavailable Android actions fail closed."
                    else
                        "DISABLED — workflows remain saved and simulated. Enable only when you are ready to permit approved device actions.",
                    color = if (liveExecutionEnabled) Color(0xFF8DE6C5) else Color(0xFFE6C27A),
                    fontSize = 10.sp
                )
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
            Column(Modifier.padding(12.dp)) {
                Text("ENGINE STATUS", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("Native flow graph: enabled", color = Color(0xFF8DE6C5), fontSize = 11.sp)
                Text("Macro triggers / actions / constraints: enabled", color = Color(0xFF8DE6C5), fontSize = 11.sp)
                Text("Automate .flo: partial block decoding + safe opaque preservation; unsupported blocks remain inert", color = Color(0xFFE6C27A), fontSize = 11.sp)
                Text("Live Android actions: disabled; sandbox only", color = Color(0xFFE6C27A), fontSize = 11.sp)
            }
        }
        ActionCapabilityPanel(observationEnabled = observationEnabled, onRequestShizukuPermission = onRequestShizukuPermission)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) { Text("IMPORT FILE") }
            OutlinedButton(onClick = { onExport(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT EVOLVE JSON") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onExportMacro(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT MACRO JSON") }
        }
        if (workflows.isNotEmpty()) {
            Text("SAVED AUTOMATIONS", style = MaterialTheme.typography.titleMedium)
            workflows.forEach { record ->
                OutlinedButton(
                    onClick = { selectedId = record.id },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (record.id == selectedId) "● " + record.name else record.name)
                }
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            label = { Text("Automation name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("VISUAL FLOW GRAPH", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { undoGraphChange() }, enabled = undoHistory.isNotEmpty()) { Text("UNDO") }
                OutlinedButton(onClick = { redoGraphChange() }, enabled = redoHistory.isNotEmpty()) { Text("REDO") }
            }
        }
        Text(
            if (pendingCanvasConnection == null) "Drag blocks to arrange. Pinch to zoom or drag blank canvas to pan. Tap an output port, then tap a target block to connect it."
            else "CONNECTING " + pendingCanvasConnection!!.second + " · tap the destination block.",
            color = if (pendingCanvasConnection == null) Color(0xFF91A3AE) else Color(0xFF8DE6C5),
            fontSize = 10.sp
        )
        KotlinFlowAutomationCanvas(
            flow = currentFlow,
            onFlowChanged = { updated ->
                nodes = updated.nodes
                edges = updated.connections
                simulationResult = null
                status = "GRAPH UPDATED"
            },
            modifier = Modifier.fillMaxWidth().height(360.dp)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("BLOCK PALETTE", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { menuExpanded = true }) { Text("ADD BLOCK +") }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                AutomationBlockType.entries
                    .filter { it != AutomationBlockType.OPAQUE_IMPORTED }
                    .forEach { type ->
                        DropdownMenuItem(
                            text = { Text(type.family + ": " + type.displayName) },
                            onClick = {
                                val config = when (type) {
                                    AutomationBlockType.LOOP -> mapOf("maxIterations" to "3")
                                    AutomationBlockType.FOR_EACH -> mapOf("container" to "[]")
                                    AutomationBlockType.TIME_OF_DAY -> mapOf("repeat" to "DAILY")
                                    AutomationBlockType.UI_TAP_NODE -> mapOf("packageName" to "", "textMode" to "EXACT", "contentDescriptionMode" to "EXACT", "allowClickableAncestor" to "false")
                                    AutomationBlockType.UI_SET_TEXT -> mapOf("packageName" to "", "textMode" to "EXACT", "contentDescriptionMode" to "EXACT", "value" to "")
                                    AutomationBlockType.UI_SET_CHECKED -> mapOf("packageName" to "", "textMode" to "EXACT", "contentDescriptionMode" to "EXACT", "checked" to "true")
                                    AutomationBlockType.UI_SCROLL -> mapOf("packageName" to "", "textMode" to "EXACT", "contentDescriptionMode" to "EXACT", "direction" to "DOWN")
                                    AutomationBlockType.UI_GLOBAL_ACTION -> mapOf("action" to "BACK")
                                    else -> emptyMap()
                                }
                                val added = AutomationNode(type = type, config = config)
                                val previous = nodes.lastOrNull()
                                nodes = nodes + added
                                val defaultPort = when (previous?.type) {
                                    AutomationBlockType.END -> null
                                    AutomationBlockType.FOR_EACH -> "DO"
                                    AutomationBlockType.SUBROUTINE, AutomationBlockType.FORK -> "OK"
                                    AutomationBlockType.CONDITION, AutomationBlockType.BRANCH,
                                    AutomationBlockType.CHECK_NETWORK, AutomationBlockType.CHECK_BATTERY,
                                    AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                                    AutomationBlockType.CHECK_TIME_RANGE -> "YES"
                                    else -> "NEXT"
                                }
                                if (previous != null && defaultPort != null &&
                                    edges.none { it.fromNodeId == previous.id && it.fromPort == defaultPort }
                                ) {
                                    edges = edges + AutomationConnection(previous.id, defaultPort, added.id)
                                }
                                menuExpanded = false
                                simulationResult = null
                                status = "ADDED " + type.name
                            }
                        )
                    }
            }
        }
        OutlinedTextField(
            value = nodeSearch,
            onValueChange = { nodeSearch = it.take(80) },
            label = { Text("Search blocks by name, type or configuration") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        val visibleNodes = nodes.withIndex().filter { (_, node) ->
            KotlinFlowGraphAdapter.matchesNodeSearch(node, nodeSearch)
        }
        Text(
            if (nodeSearch.isBlank()) "${nodes.size} BLOCKS" else "${visibleNodes.size} / ${nodes.size} MATCHING BLOCKS",
            color = Color(0xFF91A3AE),
            fontSize = 10.sp
        )
        if (nodes.isEmpty()) Text("No blocks yet. Add a trigger to begin.", color = Color(0xFF91A3AE))
        else if (visibleNodes.isEmpty()) Text("No blocks match this search.", color = Color(0xFF91A3AE))
        visibleNodes.forEach { indexed ->
            val index = indexed.index
            val node = indexed.value
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text((index + 1).toString() + ". " + node.type.family, color = Color(0xFF39D5C8), fontSize = 10.sp)
                        Text(node.type.name, color = Color(0xFF91A3AE), fontSize = 9.sp)
                    }
                    Text(node.title, color = Color(0xFFD7E2E8))
                    val parameterKey = when (node.type) {
                        AutomationBlockType.NETWORK_AVAILABLE, AutomationBlockType.NETWORK_LOST,
                        AutomationBlockType.NETWORK_VALIDATED, AutomationBlockType.NETWORK_UNVALIDATED -> null
                        AutomationBlockType.WIFI_CONNECTED, AutomationBlockType.WIFI_DISCONNECTED,
                        AutomationBlockType.CHECK_WIFI_SSID -> "ssid"
                        AutomationBlockType.BATTERY_CHANGED, AutomationBlockType.CHECK_BATTERY -> "thresholdPercent"
                        AutomationBlockType.TIME_OF_DAY, AutomationBlockType.CHECK_TIME_RANGE -> "time"
                        AutomationBlockType.APP_FOREGROUND, AutomationBlockType.OPEN_APP,
                        AutomationBlockType.APP_KILL, AutomationBlockType.NOTIFICATION_RECEIVED -> "packageName"
                        AutomationBlockType.SET_WIFI_STATE, AutomationBlockType.SET_BLUETOOTH_STATE,
                        AutomationBlockType.SET_AIRPLANE_MODE_STATE -> "enabled"
                        AutomationBlockType.SHOW_TOAST -> "message"
                        AutomationBlockType.WAIT, AutomationBlockType.DELAY_UNTIL -> "durationMs"
                        AutomationBlockType.SET_VARIABLE -> "value"
                        AutomationBlockType.SHOW_NOTIFICATION, AutomationBlockType.LOG_EVENT -> "message"
                        AutomationBlockType.HTTP_REQUEST -> "url"
                        AutomationBlockType.SHELL_COMMAND -> "command"
                        AutomationBlockType.LOOP -> "maxIterations"
                        AutomationBlockType.FOR_EACH -> "container"
                        AutomationBlockType.SUBROUTINE -> "returnVariables"
                        AutomationBlockType.FORK -> "stopWithParent"
                        AutomationBlockType.FIBER_STOP -> "fiberUri"
                        AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> "expression"
                        AutomationBlockType.UI_TAP_NODE, AutomationBlockType.UI_SET_TEXT,
                        AutomationBlockType.UI_SET_CHECKED, AutomationBlockType.UI_SCROLL,
                        AutomationBlockType.UI_GLOBAL_ACTION -> null
                        else -> "filter"
                    }
                    if (node.type == AutomationBlockType.NETWORK_VALIDATED ||
                        node.type == AutomationBlockType.NETWORK_UNVALIDATED
                    ) {
                        listOf("wifi", "validated", "metered").forEach { key ->
                            OutlinedTextField(
                                value = node.config[key] ?: "",
                                onValueChange = { value ->
                                    val normalized = value.trim().lowercase().take(5)
                                    nodes = nodes.map { current ->
                                        if (current.id == node.id) {
                                            val updated = if (normalized.isBlank() || normalized == "any") current.config - key
                                                else current.config + (key to normalized)
                                            current.copy(config = updated)
                                        } else current
                                    }
                                },
                                label = { Text("$key filter: any / true / false") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    }
                    if (node.type == AutomationBlockType.CHECK_TIME_RANGE) {
                        listOf("startTime", "endTime").forEach { key ->
                            OutlinedTextField(
                                value = node.config[key] ?: "",
                                onValueChange = { value ->
                                    nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it }
                                },
                                label = { Text("$key (HH:mm)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    }
                    if (node.type == AutomationBlockType.CONDITION) {
                        when (node.config["expression"]) {
                            "appForeground" -> {
                                listOf("packageName", "className").forEach { key ->
                                    OutlinedTextField(
                                        value = node.config[key] ?: "",
                                        onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it } },
                                        label = { Text(key) },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true
                                    )
                                }
                            }
                            "wifiConnected" -> OutlinedTextField(
                                value = node.config["ssid"] ?: "",
                                onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + ("ssid" to value)) else it } },
                                label = { Text("ssid") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            "batteryLevel" -> listOf("minLevel", "maxLevel").forEach { key ->
                                OutlinedTextField(
                                    value = node.config[key] ?: "",
                                    onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it } },
                                    label = { Text(key) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                            "appInstalled" -> OutlinedTextField(
                                value = node.config["packageName"] ?: "",
                                onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + ("packageName" to value)) else it } },
                                label = { Text("packageName") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            "screenBrightness" -> listOf("minLevel", "maxLevel").forEach { key ->
                                OutlinedTextField(
                                    value = node.config[key] ?: "",
                                    onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it } },
                                    label = { Text(key) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                        }
                    }
                    if (node.type == AutomationBlockType.FORK) {
                        listOf("childFiberUriVariable", "parentFiberUriVariable").forEach { key ->
                            OutlinedTextField(
                                value = node.config[key] ?: "",
                                onValueChange = { value ->
                                    nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it }
                                },
                                label = { Text(key) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    }
                    if (node.type == AutomationBlockType.FOR_EACH) {
                        listOf("valueVariable", "indexVariable", "keyVariable", "until").forEach { key ->
                            OutlinedTextField(
                                value = node.config[key] ?: "",
                                onValueChange = { value ->
                                    nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it }
                                },
                                label = { Text(key) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                    }
                    if (node.type == AutomationBlockType.SET_VARIABLE) {
                        OutlinedTextField(
                            value = node.config["name"] ?: "",
                            onValueChange = { value -> nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + ("name" to value)) else it } },
                            label = { Text("variable name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                    if (parameterKey != null) {
                        OutlinedTextField(
                            value = node.config[parameterKey] ?: "",
                            onValueChange = { value ->
                                nodes = nodes.map { current ->
                                    if (current.id == node.id) current.copy(config = current.config + (parameterKey to value))
                                    else current
                                }
                            },
                            label = { Text(parameterKey) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                    if (node.type == AutomationBlockType.TIME_OF_DAY) {
                        val repeatMode = (node.config["repeat"] ?: "DAILY").uppercase()
                        OutlinedTextField(
                            value = node.config["repeat"] ?: "DAILY",
                            onValueChange = { value ->
                                val normalized = value.uppercase().filter { it.isLetter() || it == '_' }.take(16)
                                nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + ("repeat" to normalized)) else it }
                            },
                            label = { Text("Repeat: DAILY / WEEKDAYS / WEEKENDS / CUSTOM / ONCE") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        if (repeatMode == "CUSTOM") {
                            OutlinedTextField(
                                value = node.config["days"] ?: "",
                                onValueChange = { value ->
                                    val normalized = value.uppercase().filter { it.isLetter() || it == ',' }.take(32)
                                    nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + ("days" to normalized)) else it }
                                },
                                label = { Text("Days: MON,TUE,WED,THU,FRI,SAT,SUN") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                        if (repeatMode == "ONCE") {
                            Text(
                                "One-time trigger is stamped to its next local occurrence when you approve this workflow.",
                                color = Color(0xFF91A3AE),
                                fontSize = 11.sp
                            )
                        }
                    }
                    val uiActionTypes = setOf(
                        AutomationBlockType.UI_TAP_NODE,
                        AutomationBlockType.UI_SET_TEXT,
                        AutomationBlockType.UI_SET_CHECKED,
                        AutomationBlockType.UI_SCROLL,
                        AutomationBlockType.UI_GLOBAL_ACTION
                    )
                    if (node.type in uiActionTypes) {
                        val updateUiConfig: (String, String) -> Unit = { key, value ->
                            nodes = nodes.map { if (it.id == node.id) it.copy(config = it.config + (key to value)) else it }
                        }
                        if (node.type != AutomationBlockType.UI_GLOBAL_ACTION) {
                            NodeConfigField(node.config["packageName"].orEmpty(), "Target package name") { updateUiConfig("packageName", it) }
                            NodeConfigField(node.config["resourceId"].orEmpty(), "View resource ID") { updateUiConfig("resourceId", it) }
                            NodeConfigField(node.config["text"].orEmpty(), "Visible text selector") { updateUiConfig("text", it) }
                            NodeConfigField(node.config["contentDescription"].orEmpty(), "Content description selector") { updateUiConfig("contentDescription", it) }
                            NodeConfigField(node.config["className"].orEmpty(), "View class selector") { updateUiConfig("className", it) }
                            NodeConfigField(node.config["textMode"] ?: "EXACT", "Text mode: EXACT / CONTAINS / STARTS_WITH") { updateUiConfig("textMode", it.uppercase()) }
                            NodeConfigField(node.config["contentDescriptionMode"] ?: "EXACT", "Description mode: EXACT / CONTAINS / STARTS_WITH") { updateUiConfig("contentDescriptionMode", it.uppercase()) }
                            NodeConfigField(node.config["occurrence"].orEmpty(), "Occurrence (zero-based; blank means unique only)") { updateUiConfig("occurrence", it) }
                        }
                        when (node.type) {
                            AutomationBlockType.UI_TAP_NODE -> NodeConfigField(node.config["allowClickableAncestor"] ?: "false", "Allow clickable ancestor: true / false") { updateUiConfig("allowClickableAncestor", it.lowercase()) }
                            AutomationBlockType.UI_SET_TEXT -> NodeConfigField(node.config["value"].orEmpty(), "Text value to enter", singleLine = false) { updateUiConfig("value", it) }
                            AutomationBlockType.UI_SET_CHECKED -> NodeConfigField(node.config["checked"] ?: "true", "Checked state: true / false") { updateUiConfig("checked", it.lowercase()) }
                            AutomationBlockType.UI_SCROLL -> NodeConfigField(node.config["direction"] ?: "DOWN", "Scroll direction: UP / DOWN / LEFT / RIGHT") { updateUiConfig("direction", it.uppercase()) }
                            AutomationBlockType.UI_GLOBAL_ACTION -> NodeConfigField(node.config["action"] ?: "BACK", "Global action: BACK / HOME / RECENTS / DISMISS_NOTIFICATION_SHADE / IME_ENTER") { updateUiConfig("action", it.uppercase()) }
                            else -> Unit
                        }
                        Text(
                            "Selectors are evaluated against the current foreground app. Ambiguous matches fail closed. Prefix a value with = to evaluate it using workflow variables; use == for a literal leading equals sign.",
                            color = Color(0xFF91A3AE),
                            fontSize = 10.sp
                        )
                    }
                    val ports = KotlinFlowGraphAdapter.inspectorOutputPortIds(node)
                    ports.forEach { port ->
                        val connected = edges.firstOrNull { it.fromNodeId == node.id && it.fromPort == port }
                        val targetName = nodes.firstOrNull { it.id == connected?.toNodeId }?.title ?: "Not connected"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(port + " → " + targetName, color = Color(0xFF91A3AE), fontSize = 10.sp)
                            OutlinedButton(onClick = { activeConnection = node.id to port }) { Text("SET") }
                        }
                        DropdownMenu(
                            expanded = activeConnection == (node.id to port),
                            onDismissRequest = { activeConnection = null }
                        ) {
                            nodes.filterNot { it.id == node.id }.forEach { target ->
                                DropdownMenuItem(
                                    text = { Text(target.title) },
                                    onClick = {
                                        edges = edges.filterNot { it.fromNodeId == node.id && it.fromPort == port } +
                                            AutomationConnection(node.id, port, target.id)
                                        activeConnection = null
                                        simulationResult = null
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Disconnect") },
                                onClick = {
                                    edges = edges.filterNot { it.fromNodeId == node.id && it.fromPort == port }
                                    activeConnection = null
                                    simulationResult = null
                                }
                            )
                        }
                    }
                    if (node.type == AutomationBlockType.OPAQUE_IMPORTED) {
                        Text("Imported block retained as opaque data. It cannot run or be edited until its source block type is supported.",
                            color = Color(0xFFE6C27A), fontSize = 10.sp)
                    }
                    OutlinedButton(onClick = {
                        nodes = nodes.filterNot { it.id == node.id }
                        edges = edges.filterNot { it.fromNodeId == node.id || it.toNodeId == node.id }
                        simulationResult = null
                    }) { Text("REMOVE BLOCK") }
                }
            }
        }
        Text("VALIDATION", style = MaterialTheme.typography.titleMedium)
        if (validation.valid) {
            Text("FLOW STRUCTURE VALID", color = Color(0xFF8DE6C5), fontSize = 11.sp)
        } else {
            validation.issues.forEach { issue ->
                Text(issue.code + ": " + issue.message, color = Color(0xFFE6C27A), fontSize = 10.sp)
            }
        }
        Button(
            onClick = {
                onSave(currentFlow)
                status = "FLOW SAVED LOCALLY"
            },
            enabled = validation.valid,
            modifier = Modifier.fillMaxWidth()
        ) { Text("SAVE AUTOMATION") }

        OutlinedButton(
            onClick = {
                onApprove(currentFlow)
                status = "EXPLICIT APPROVAL REQUESTED — SEE STATUS"
            },
            enabled = validation.valid && selectedRecord != null && selectedRecord.status != "APPROVED",
            modifier = Modifier.fillMaxWidth()
        ) { Text("APPROVE SAVED WORKFLOW") }

        if (selectedRecord?.status == "APPROVED") {
            OutlinedButton(
                onClick = {
                    onRevoke(selectedRecord.id)
                    status = "APPROVAL REVOCATION REQUESTED"
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("REVOKE WORKFLOW APPROVAL") }
        }

        Button(
            onClick = { onRun(currentFlow); status = "EXECUTION REQUEST QUEUED — RELEASE GATE ENFORCED" },
            enabled = validation.valid && selectedRecord?.status == "APPROVED" && liveExecutionEnabled,
            modifier = Modifier.fillMaxWidth()
        ) { Text("QUEUE APPROVED DEVICE EXECUTION") }

        OutlinedTextField(
            value = repeatMinutes,
            onValueChange = { repeatMinutes = it.filter(Char::isDigit).take(5) },
            label = { Text("Repeat interval in minutes (15–10080)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedButton(
            onClick = {
                onSchedule(currentFlow, repeatMinutes.toLong())
                status = "PERSISTENT BACKGROUND SCHEDULE REQUESTED"
            },
            enabled = validation.valid && selectedRecord?.status == "APPROVED" && liveExecutionEnabled &&
                (repeatMinutes.toLongOrNull() ?: 0L) in 15L..10_080L,
            modifier = Modifier.fillMaxWidth()
        ) { Text("SCHEDULE REPEATING WORKFLOW") }

        OutlinedTextField(
            value = dailyTime,
            onValueChange = { dailyTime = it.take(5) },
            label = { Text("Daily local time (HH:mm)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedButton(
            onClick = {
                onScheduleDaily(currentFlow, dailyTime)
                status = "DAILY LOCAL-TIME TRIGGER SCHEDULED"
            },
            enabled = validation.valid && selectedRecord?.status == "APPROVED" && liveExecutionEnabled &&
                runCatching { java.time.LocalTime.parse(dailyTime) }.isSuccess,
            modifier = Modifier.fillMaxWidth()
        ) { Text("SCHEDULE DAILY AT THIS TIME") }

        Text(
            "Schedules are stored by Android WorkManager and can resume after process death or reboot. Android battery policies may still defer execution.",
            color = Color(0xFF91A3AE), fontSize = 10.sp
        )

        Text("SANDBOX TEST", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = simulationTrigger,
            onValueChange = { simulationTrigger = it.take(80) },
            label = { Text("Simulated trigger name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Button(
            onClick = { simulationResult = simulator.run(currentFlow, simulationTrigger, VirtualDeviceState()) },
            enabled = validation.valid,
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN VIRTUAL FLOW") }
        simulationResult?.let { result ->
            Text(if (result.completed) "SIMULATION PASSED" else "SIMULATION STOPPED",
                color = if (result.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
            result.trace.forEach { line -> Text(line, color = Color(0xFF91A3AE), fontSize = 10.sp) }
            result.blockedReason?.let { Text(it, color = Color(0xFFE6C27A), fontSize = 10.sp) }
        }
        Text(status, color = Color(0xFF39D5C8), fontSize = 10.sp)
        Text(
            "This editor supports manual block ordering and explicit output-to-block connections. Live actions use Android capabilities available on this device; unsupported or OS-restricted actions are reported in execution history. Full Automate block decoding remains in progress.",
            color = Color(0xFF91A3AE), fontSize = 10.sp
        )
    }
}


@Composable
private fun NodeConfigField(
    value: String,
    label: String,
    singleLine: Boolean = true,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 4
    )
}
