package com.maino.evolve.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automation.AutomateFloBlockSummary
import com.maino.evolve.automation.AutomateFloNativeTranslator
import org.json.JSONArray
import org.json.JSONObject
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationFlowSimulator
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.AutomationSimulationResult
import com.maino.evolve.engine.SafeFlowExecutionResult
import com.maino.evolve.automation.SafeConditionExpression
import com.maino.evolve.automation.VirtualDeviceState
import com.maino.evolve.data.WorkflowRecord

@Composable
fun AutomationStudio(
    workflows: List<WorkflowRecord>,
    onSave: (AutomationFlow) -> Unit,
    onImport: () -> Unit,
    onExport: (AutomationFlow) -> Unit,
    onExportMacro: (AutomationFlow) -> Unit,
    onExportFlo: (AutomationFlow) -> Unit,
    onRunLocalFlow: (AutomationFlow, Map<String, String>, (SafeFlowExecutionResult) -> Unit) -> Unit,
    onSchedule: (String, Long, Long, Int) -> Unit,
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
    var flowVariables by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(loadedFlow?.variables.orEmpty())
    }
    var variableName by remember(selectedRecord?.id) { mutableStateOf("") }
    var variableValue by remember(selectedRecord?.id) { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var activeConnection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf("FLOW EDITOR READY") }
    var simulationTrigger by remember { mutableStateOf("MANUAL") }
    var scheduleStartMinutes by remember(selectedRecord?.id) { mutableStateOf("15") }
    var scheduleIntervalMinutes by remember(selectedRecord?.id) { mutableStateOf("0") }
    var scheduleMaximumRuns by remember(selectedRecord?.id) { mutableStateOf("1") }
    var sandboxBattery by remember { mutableStateOf("75") }
    var sandboxSsid by remember { mutableStateOf("") }
    var sandboxNetworkAvailable by remember { mutableStateOf(true) }
    var sandboxCharging by remember { mutableStateOf(false) }
    var simulationResult by remember { mutableStateOf<AutomationSimulationResult?>(null) }
    var localExecutionResult by remember(selectedRecord?.id) { mutableStateOf<SafeFlowExecutionResult?>(null) }
    val validator = remember { AutomationFlowValidator() }
    val simulator = remember { AutomationFlowSimulator() }
    val currentFlow = AutomationFlow(
        id = selectedRecord?.id ?: "draft-" + name.hashCode(),
        name = name,
        nodes = nodes,
        connections = edges,
        variables = flowVariables,
        constraints = loadedFlow?.constraints.orEmpty(),
        sourceFormat = loadedFlow?.sourceFormat ?: "MAINO_FLOW_V1",
        sourceVersion = loadedFlow?.sourceVersion ?: "1",
        sourceExtensions = loadedFlow?.sourceExtensions.orEmpty(),
        sourceVariablesJson = loadedFlow?.sourceVariablesJson,
        sourceConstraintsJson = loadedFlow?.sourceConstraintsJson
    )
    val validation = validator.validate(currentFlow)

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
            Column(Modifier.padding(12.dp)) {
                Text("ENGINE STATUS", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("Native flow graph: enabled", color = Color(0xFF8DE6C5), fontSize = 11.sp)
                Text("Macro triggers / actions / constraints: enabled", color = Color(0xFF8DE6C5), fontSize = 11.sp)
                Text("Automate .flo: partial decoder for format v114; unknown blocks and versions are retained unchanged", color = Color(0xFFE6C27A), fontSize = 11.sp)
                Text("Local safe runtime: enabled; device actions remain blocked", color = Color(0xFFE6C27A), fontSize = 11.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) { Text("IMPORT FILE") }
            OutlinedButton(onClick = { onExport(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT EVOLVE JSON") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onExportMacro(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT MACRO JSON") }
            OutlinedButton(
                onClick = { onExportFlo(currentFlow) },
                enabled = (currentFlow.sourceFormat.startsWith("LLAMALAB_FLO") &&
                    currentFlow.nodes.any { it.config["rawBase64"].orEmpty().isNotBlank() }) ||
                    currentFlow.sourceExtensions.containsKey("originalFloBase64"),
                modifier = Modifier.weight(1f)
            ) { Text("EXPORT ORIGINAL .FLO") }
        }
        val floSource = currentFlow.nodes.firstOrNull { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        val floJson = floSource?.config?.get("parsedBlocksJson")
        if (!floJson.isNullOrBlank() && currentFlow.sourceFormat == "LLAMALAB_FLO_OPAQUE") {
            Button(
                onClick = {
                    val translated = runCatching {
                        val array = JSONArray(floJson)
                        val blocks = (0 until array.length()).map { index ->
                            val item = array.getJSONObject(index)
                            val fields = item.optJSONObject("fields") ?: JSONObject()
                            val links = item.optJSONObject("connections") ?: JSONObject()
                            AutomateFloBlockSummary(
                                statementId = item.getLong("statementId"),
                                typeId = item.getInt("typeId"),
                                typeName = item.getString("typeName"),
                                cellX = item.optLong("cellX"),
                                cellY = item.optLong("cellY"),
                                fields = fields.keys().asSequence().associateWith { fields.getString(it) },
                                connections = links.keys().asSequence().associateWith { links.getLong(it) }
                            )
                        }
                        AutomateFloNativeTranslator.translate(
                            name = name,
                            blocks = blocks,
                            sourceVersion = currentFlow.sourceVersion.toIntOrNull() ?: 114,
                            originalBase64 = floSource?.config?.get("rawBase64").orEmpty()
                        )
                    }
                    translated.onSuccess { report ->
                        onSave(report.flow)
                        status = "TRANSLATED ${report.convertedCount} BLOCKS • ${report.opaqueCount} OPAQUE • ORIGINAL RETAINED"
                        simulationResult = null
                    }.onFailure { error ->
                        status = "TRANSLATION REJECTED: " + (error.message ?: "invalid graph")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("CONVERT TO EDITABLE NATIVE DRAFT") }
            Text("Conversion preserves graph links and source bytes. Unmapped blocks remain opaque; no device actions are executed.",
                color = Color(0xFFE6C27A), fontSize = 10.sp)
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
        if (selectedRecord?.origin == "INFERRED") {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("USER-CONFIRMED TASK PURPOSE", color = Color(0xFF39D5C8), fontSize = 10.sp)
                    Text(selectedRecord.userPurpose.ifBlank { "Purpose not yet confirmed." }, color = Color(0xFFD7E2E8), fontSize = 12.sp)
                    Text("Purpose is context only. Workflow approval and execution permissions remain separate.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("FLOW VARIABLES", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("Define reusable starting values for branch conditions. Runtime SET VARIABLE blocks can update these values during a simulation.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                OutlinedTextField(
                    value = variableName,
                    onValueChange = { variableName = it.take(128) },
                    label = { Text("Variable name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = variableValue,
                    onValueChange = { variableValue = it.take(512) },
                    label = { Text("Initial value") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Button(
                    onClick = {
                        val key = variableName.trim()
                        val reserved = SafeConditionExpression.builtInVariableNames
                        if (key.isBlank()) {
                            status = "VARIABLE NAME REQUIRED"
                        } else if (!SafeConditionExpression.isValidVariableName(key)) {
                            status = "INVALID VARIABLE NAME: use letters, numbers, underscores or dot-separated names"
                        } else if (key in reserved) {
                            status = "RESERVED DEVICE VARIABLE: " + key
                        } else if (flowVariables.size >= 250 && key !in flowVariables) {
                            status = "FLOW VARIABLE LIMIT REACHED"
                        } else {
                            flowVariables = flowVariables + (key to variableValue)
                            variableName = ""
                            variableValue = ""
                            simulationResult = null
                            status = "VARIABLE SAVED: " + key
                        }
                    },
                    enabled = variableName.isNotBlank() &&
                        (variableName.trim() in flowVariables || flowVariables.size < 250),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ADD / UPDATE VARIABLE") }
                flowVariables.toSortedMap().forEach { (key, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(key, color = Color(0xFFD7E2E8), fontSize = 11.sp)
                            Text(value, color = Color(0xFF91A3AE), fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = {
                            variableName = key
                            variableValue = value
                        }) { Text("EDIT") }
                        OutlinedButton(onClick = {
                            flowVariables = flowVariables - key
                            simulationResult = null
                            status = "VARIABLE REMOVED: " + key
                        }) { Text("REMOVE") }
                    }
                }
            }
        }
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
                                val config = if (type == AutomationBlockType.LOOP) mapOf("maxIterations" to "3") else emptyMap()
                                val added = AutomationNode(type = type, config = config)
                                val previous = nodes.lastOrNull()
                                nodes = nodes + added
                                if (previous != null && edges.none { it.fromNodeId == previous.id && it.fromPort == "NEXT" }) {
                                    edges = edges + AutomationConnection(previous.id, "NEXT", added.id)
                                }
                                menuExpanded = false
                                simulationResult = null
                                status = "ADDED " + type.name
                            }
                        )
                    }
            }
        }
        if (nodes.isEmpty()) Text("No blocks yet. Add a trigger to begin.", color = Color(0xFF91A3AE))
        nodes.forEachIndexed { index, node ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text((index + 1).toString() + ". " + node.type.family, color = Color(0xFF39D5C8), fontSize = 10.sp)
                        Text(node.type.name, color = Color(0xFF91A3AE), fontSize = 9.sp)
                    }
                    Text(node.title, color = Color(0xFFD7E2E8))
                    val parameterKey = when (node.type) {
                        AutomationBlockType.WIFI_CONNECTED, AutomationBlockType.WIFI_DISCONNECTED,
                        AutomationBlockType.CHECK_WIFI_SSID -> "ssid"
                        AutomationBlockType.BATTERY_CHANGED, AutomationBlockType.CHECK_BATTERY -> "thresholdPercent"
                        AutomationBlockType.TIME_OF_DAY, AutomationBlockType.CHECK_TIME_RANGE -> "time"
                        AutomationBlockType.APP_FOREGROUND, AutomationBlockType.OPEN_APP,
                        AutomationBlockType.NOTIFICATION_RECEIVED -> "packageName"
                        AutomationBlockType.WAIT, AutomationBlockType.DELAY_UNTIL -> "durationMs"
                        AutomationBlockType.SET_VARIABLE -> "value"
                        AutomationBlockType.SHOW_NOTIFICATION, AutomationBlockType.LOG_EVENT -> "message"
                        AutomationBlockType.HTTP_REQUEST -> "url"
                        AutomationBlockType.SHELL_COMMAND -> "command"
                        AutomationBlockType.LOOP -> "maxIterations"
                        AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> "expression"
                        else -> "filter"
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
                    if (node.type == AutomationBlockType.BRANCH || node.type == AutomationBlockType.CONDITION) {
                        Text(
                            "Condition syntax: battery <= 20 && charging == false • built-ins: battery, batteryPercent, charging, wifiSsid, networkAvailable, simulatedLogEntries. Also supports flow variables. Operators: ==, !=, >, >=, <, <=, &&, ||, ! and parentheses. Text values need quotes.",
                            color = Color(0xFF91A3AE),
                            fontSize = 10.sp
                        )
                    }
                    val ports = when (node.type) {
                        AutomationBlockType.BRANCH, AutomationBlockType.CONDITION,
                        AutomationBlockType.CHECK_NETWORK, AutomationBlockType.CHECK_BATTERY,
                        AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                        AutomationBlockType.CHECK_TIME_RANGE -> listOf("NEXT", "YES", "NO")
                        AutomationBlockType.LOOP -> listOf("NEXT", "ERROR")
                        else -> listOf("NEXT")
                    }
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
                        if (currentFlow.sourceFormat == "LLAMALAB_FLO_OPAQUE") {
                            Text(
                                "Automate version " + (node.config["automateVersion"] ?: "unknown") +
                                    " • " + (node.config["decodedBlockCount"] ?: "0") +
                                    " block(s) decoded • " + (node.config["decoderStatus"] ?: "OPAQUE"),
                                color = Color(0xFF39D5C8), fontSize = 10.sp
                            )
                            node.config["unsupportedVersion"]?.takeIf { it.isNotBlank() }?.let {
                                Text("Format version " + it + " is not verified for decoding. Original binary is retained.",
                                    color = Color(0xFFE6C27A), fontSize = 10.sp)
                            }
                            node.config["unsupportedTypeId"]?.takeIf { it.isNotBlank() }?.let {
                                Text("Stopped safely at unsupported object type " + it +
                                    " (byte " + (node.config["failureOffset"] ?: "?") + ").",
                                    color = Color(0xFFE6C27A), fontSize = 10.sp)
                            }
                            node.config["decodedBlocks"]?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = Color(0xFF91A3AE), fontSize = 9.sp)
                            }
                            Text("Original .flo bytes remain attached for lossless export; decoded blocks are inspection-only.",
                                color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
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

        Text("SANDBOX TEST", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = simulationTrigger,
            onValueChange = { simulationTrigger = it.take(80) },
            label = { Text("Simulated trigger name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Text("VIRTUAL DEVICE STATE", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = sandboxBattery,
            onValueChange = { sandboxBattery = it.filter(Char::isDigit).take(3) },
            label = { Text("Battery percentage (0–100)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        OutlinedTextField(
            value = sandboxSsid,
            onValueChange = { sandboxSsid = it.take(128) },
            label = { Text("Connected Wi-Fi SSID") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Network available", color = Color(0xFFD7E2E8))
            Checkbox(checked = sandboxNetworkAvailable, onCheckedChange = { sandboxNetworkAvailable = it })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Device charging", color = Color(0xFFD7E2E8))
            Checkbox(checked = sandboxCharging, onCheckedChange = { sandboxCharging = it })
        }
        Button(
            onClick = {
                val battery = sandboxBattery.toIntOrNull()
                if (battery == null || battery !in 0..100) {
                    simulationResult = AutomationSimulationResult(
                        false, listOf("BLOCKED: battery percentage must be between 0 and 100."),
                        VirtualDeviceState(), "Invalid virtual battery percentage."
                    )
                } else {
                    simulationResult = simulator.run(
                        currentFlow,
                        simulationTrigger,
                        VirtualDeviceState(
                            networkAvailable = sandboxNetworkAvailable,
                            batteryPercent = battery,
                            charging = sandboxCharging,
                            wifiSsid = sandboxSsid
                        )
                    )
                }
            },
            enabled = validation.valid,
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN VIRTUAL FLOW") }
        simulationResult?.let { result ->
            Text(if (result.completed) "SIMULATION PASSED" else "SIMULATION STOPPED",
                color = if (result.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
            result.trace.forEach { line -> Text(line, color = Color(0xFF91A3AE), fontSize = 10.sp) }
            result.blockedReason?.let { Text(it, color = Color(0xFFE6C27A), fontSize = 10.sp) }
        }
        Button(
            onClick = {
                val battery = sandboxBattery.toIntOrNull()
                if (battery == null || battery !in 0..100) {
                    localExecutionResult = SafeFlowExecutionResult(
                        false, listOf("BLOCKED: battery percentage must be between 0 and 100."),
                        flowVariables, "Invalid runtime battery percentage."
                    )
                } else {
                    localExecutionResult = null
                    val inputs = mapOf(
                        "networkAvailable" to sandboxNetworkAvailable.toString(),
                        "batteryPercent" to battery.toString(),
                        "charging" to sandboxCharging.toString(),
                        "wifiSsid" to sandboxSsid
                    )
                    onRunLocalFlow(currentFlow, inputs) { result -> localExecutionResult = result }
                }
            },
            enabled = validation.valid,
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN LOCAL SAFE FLOW") }
        if (selectedRecord?.status == "APPROVED" && selectedRecord.approvedAt != null) {
            val startMinutes = scheduleStartMinutes.toLongOrNull()
            val intervalMinutes = scheduleIntervalMinutes.toLongOrNull()
            val maximumRuns = scheduleMaximumRuns.toIntOrNull()
            val scheduleInputsValid = startMinutes != null && startMinutes in 1L..525_600L &&
                intervalMinutes != null && intervalMinutes in 0L..525_600L &&
                (intervalMinutes == 0L || intervalMinutes >= 15L) &&
                maximumRuns != null && maximumRuns in 1..10_000 &&
                (intervalMinutes != 0L || maximumRuns == 1)
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("DURABLE SCHEDULE", color = Color(0xFF39D5C8), fontSize = 11.sp)
                    Text("Only an approved workflow with current approval can be scheduled. WorkManager persists the request across app restarts; Android may defer execution for Doze or battery policy. Missed intervals are skipped, not replayed in a burst.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                    OutlinedTextField(
                        value = scheduleStartMinutes,
                        onValueChange = { scheduleStartMinutes = it.filter(Char::isDigit).take(6) },
                        label = { Text("First run in minutes (1–525600)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = scheduleIntervalMinutes,
                        onValueChange = { scheduleIntervalMinutes = it.filter(Char::isDigit).take(6) },
                        label = { Text("Repeat interval in minutes (0 = once; minimum 15)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = scheduleMaximumRuns,
                        onValueChange = { scheduleMaximumRuns = it.filter(Char::isDigit).take(5) },
                        label = { Text("Maximum runs (1–10000)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val start = startMinutes ?: return@Button
                            val interval = intervalMinutes ?: return@Button
                            val runs = maximumRuns ?: return@Button
                            val now = System.currentTimeMillis()
                            val firstRun = now + start * 60_000L
                            onSchedule(selectedRecord.id, firstRun, interval * 60_000L, runs)
                            status = "SCHEDULE REQUEST SUBMITTED"
                        },
                        enabled = scheduleInputsValid,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("SCHEDULE APPROVED WORKFLOW") }
                    if (!scheduleInputsValid) {
                        Text("Check the schedule values. Recurring intervals must be at least 15 minutes; one-time schedules require one run.", color = Color(0xFFE6C27A), fontSize = 10.sp)
                    }
                }
            }
        }
        localExecutionResult?.let { result ->
            Text(if (result.completed) "LOCAL EXECUTION COMPLETED" else "LOCAL EXECUTION BLOCKED",
                color = if (result.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
            Text("Steps executed: ${result.stepsExecuted}", color = Color(0xFF91A3AE), fontSize = 10.sp)
            result.trace.forEach { line -> Text(line, color = Color(0xFF91A3AE), fontSize = 10.sp) }
            result.blockedReason?.let { Text(it, color = Color(0xFFE6C27A), fontSize = 10.sp) }
        }
        Text(status, color = Color(0xFF39D5C8), fontSize = 10.sp)
        Text(
            "This editor supports manual block ordering and explicit output-to-block connections. The local runtime executes bounded control flow, cancellable waits and local log events. Device-control and external actions remain blocked unless a separately approved provider is integrated. Inputs here are explicit test values, not live device state.",
            color = Color(0xFF91A3AE), fontSize = 10.sp
        )
    }
}
