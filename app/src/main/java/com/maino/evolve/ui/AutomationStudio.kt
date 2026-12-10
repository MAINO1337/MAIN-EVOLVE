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
import java.util.UUID

@Composable
fun AutomationStudio(
    workflows: List<WorkflowRecord>,
    onSave: (AutomationFlow) -> Unit,
    onImport: () -> Unit,
    onExport: (AutomationFlow) -> Unit,
    onExportMacro: (AutomationFlow) -> Unit,
    onExportAutomateFlo: (AutomationFlow) -> Unit,
    onClose: () -> Unit
) {
    var selectedId by remember(workflows) { mutableStateOf(workflows.firstOrNull()?.id) }
    var draftId by remember { mutableStateOf(UUID.randomUUID().toString()) }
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
    var menuExpanded by remember { mutableStateOf(false) }
    var activeConnection by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf("FLOW EDITOR READY") }
    var simulationTrigger by remember { mutableStateOf("MANUAL") }
    var simulationResult by remember { mutableStateOf<AutomationSimulationResult?>(null) }
    val validator = remember { AutomationFlowValidator() }
    val simulator = remember { AutomationFlowSimulator() }
    val currentFlow = AutomationFlow(
        id = selectedRecord?.id ?: draftId,
        name = name,
        nodes = nodes,
        connections = edges,
        variables = loadedFlow?.variables ?: emptyMap(),
        constraints = loadedFlow?.constraints ?: emptyList(),
        sourceFormat = loadedFlow?.sourceFormat ?: "MAINO_FLOW_V1",
        sourceVersion = loadedFlow?.sourceVersion ?: "1"
    )
    val validation = validator.validate(currentFlow)
    val canExportOriginalFlo = currentFlow.sourceFormat in setOf("LLAMALAB_FLO_OPAQUE", "LLAMALAB_FLO_DECODED_V114") &&
        currentFlow.nodes.count { !it.config["rawBase64"].isNullOrBlank() } == 1 &&
        (currentFlow.sourceFormat != "LLAMALAB_FLO_OPAQUE" ||
            (currentFlow.nodes.size == 1 && currentFlow.nodes.single().type == AutomationBlockType.OPAQUE_IMPORTED))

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
                Text("Automate .flo: envelope recognition + byte-preserving archive; graph decoding disabled pending verified block schemas", color = Color(0xFFE6C27A), fontSize = 11.sp)
                Text("Live Android actions: disabled; sandbox only", color = Color(0xFFE6C27A), fontSize = 11.sp)
            }
        }
        OutlinedButton(
            onClick = {
                selectedId = null
                draftId = UUID.randomUUID().toString()
                name = "New automation"
                nodes = listOf(AutomationNode(type = AutomationBlockType.TRIGGER))
                edges = emptyList()
                simulationResult = null
                status = "NEW FLOW CREATED"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("＋ NEW FLOW") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) { Text("IMPORT FILE") }
            OutlinedButton(onClick = { onExport(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT EVOLVE JSON") }
        }
        if (canExportOriginalFlo) {
            OutlinedButton(
                onClick = { onExportAutomateFlo(currentFlow) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("EXPORT ORIGINAL AUTOMATE .FLO") }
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
                                if (previous != null &&
                                    previous.type != AutomationBlockType.END &&
                                    edges.none { it.fromNodeId == previous.id && it.fromPort == "NEXT" }
                                ) {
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
            val isOpaqueArchive = node.type == AutomationBlockType.OPAQUE_IMPORTED &&
                !node.config["rawBase64"].isNullOrBlank()
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text((index + 1).toString() + ". " + node.type.family, color = Color(0xFF39D5C8), fontSize = 10.sp)
                        Text(node.type.name, color = Color(0xFF91A3AE), fontSize = 9.sp)
                    }
                    if (!isOpaqueArchive) {
                        OutlinedTextField(
                            value = node.title,
                            onValueChange = { value ->
                                nodes = nodes.map { current ->
                                    if (current.id == node.id) current.copy(title = value.take(100)) else current
                                }
                            },
                            label = { Text("Block title") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            OutlinedButton(
                                onClick = {
                                    val reordered = nodes.toMutableList()
                                    val moved = reordered.removeAt(index)
                                    reordered.add(index - 1, moved)
                                    nodes = reordered
                                },
                                enabled = index > 0
                            ) { Text("MOVE UP") }
                            OutlinedButton(
                                onClick = {
                                    val reordered = nodes.toMutableList()
                                    val moved = reordered.removeAt(index)
                                    reordered.add(index + 1, moved)
                                    nodes = reordered
                                },
                                enabled = index < nodes.lastIndex
                            ) { Text("MOVE DOWN") }
                        }
                    } else {
                        Text(node.title, color = Color(0xFFD7E2E8))
                    }
                    if (!isOpaqueArchive) {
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
                            label = {
                                Text(
                                    if (node.type == AutomationBlockType.BRANCH || node.type == AutomationBlockType.CONDITION)
                                        "Condition expression"
                                    else parameterKey
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        if (node.type == AutomationBlockType.BRANCH || node.type == AutomationBlockType.CONDITION) {
                            Text(
                                "Examples: wifi == HOME · battery <= 20 · charging. " +
                                    "Use variables set earlier in the flow. Missing values stop simulation safely.",
                                color = Color(0xFF91A3AE),
                                fontSize = 10.sp
                            )
                        }
                    }
                    val ports = when (node.type) {
                        AutomationBlockType.END -> emptyList()
                        AutomationBlockType.BRANCH, AutomationBlockType.CONDITION,
                        AutomationBlockType.CHECK_NETWORK, AutomationBlockType.CHECK_BATTERY,
                        AutomationBlockType.CHECK_CHARGING, AutomationBlockType.CHECK_WIFI_SSID,
                        AutomationBlockType.CHECK_TIME_RANGE -> listOf("NEXT", "YES", "NO")
                        AutomationBlockType.LOOP -> listOf("NEXT", "ERROR")
                        else -> listOf("NEXT")
                    }
                    if (node.type == AutomationBlockType.END) {
                        Text("TERMINAL BLOCK — no outgoing connections.", color = Color(0xFF8DE6C5), fontSize = 10.sp)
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
                        node.config["inspectionSummary"]?.let { summary ->
                            Text(summary, color = Color(0xFF91A3AE), fontSize = 10.sp)
                        }
                        node.config["compatibilityLevel"]?.let { level ->
                            Text("FORMAT STATUS: " + level, color = Color(0xFFE6C27A), fontSize = 9.sp)
                        }
                        node.config["graphDecodeStatus"]?.let { graphStatus ->
                            Text("GRAPH STATUS: " + graphStatus, color = Color(0xFFE6C27A), fontSize = 9.sp)
                        }
                        node.config["graphCompatibilitySummary"]?.let { compatibility ->
                            Text(compatibility, color = Color(0xFFE6C27A), fontSize = 10.sp)
                        }
                        node.config["sourceFilename"]?.let { source ->
                            Text("SOURCE FILE: " + source, color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                        node.config["detectionMethod"]?.let { method ->
                            Text("DETECTED BY: " + method, color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                        node.config["filenameExtensionMismatch"]?.takeIf { it == "true" }?.let {
                            Text("FILE NAME WARNING: content is Automate .flo but extension is not .flo", color = Color(0xFFE6C27A), fontSize = 9.sp)
                        }
                        node.config["payloadByteCount"]?.let { payload ->
                            Text("OPAQUE PAYLOAD: " + payload + " bytes (not decoded)", color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                        node.config["versionProfile"]?.let { profile ->
                            Text(profile, color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                        node.config["sha256"]?.let { digest ->
                            Text("SHA-256: " + digest.take(20) + "…", color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                        node.config["textPreview"]?.takeIf { it.isNotBlank() }?.let { preview ->
                            Text("RAW PRINTABLE TEXT PREVIEW (not decoded fields)", color = Color(0xFFE6C27A), fontSize = 9.sp)
                            preview.split("\n").take(20).forEach { fragment ->
                                Text(fragment, color = Color(0xFF91A3AE), fontSize = 10.sp)
                            }
                        }
                        Text("Graph decoder: not yet available. Original .flo bytes remain preserved.",
                            color = Color(0xFFE6C27A), fontSize = 9.sp)
                    }
                    if (!isOpaqueArchive) {
                        OutlinedButton(onClick = {
                            nodes = nodes.filterNot { it.id == node.id }
                            edges = edges.filterNot { it.fromNodeId == node.id || it.toNodeId == node.id }
                            simulationResult = null
                        }) { Text("REMOVE BLOCK") }
                    } else {
                        Text("ARCHIVE RECORD LOCKED — create a new flow to edit or experiment without changing the preserved source.",
                            color = Color(0xFF8DE6C5), fontSize = 9.sp)
                    }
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
            "This editor supports manual block ordering and explicit output-to-block connections. The runtime is virtual-only. Full Automate block decoding, native MacroDroid backup compatibility, Rish interactive TTY, and approved live actions remain separate milestones.",
            color = Color(0xFF91A3AE), fontSize = 10.sp
        )
    }
}
