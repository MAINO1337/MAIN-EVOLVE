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
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.data.WorkflowRecord

@Composable
fun AutomationStudio(
    workflows: List<WorkflowRecord>,
    onSave: (AutomationFlow) -> Unit,
    onImport: () -> Unit,
    onExport: (AutomationFlow) -> Unit,
    onClose: () -> Unit
) {
    var selectedId by remember(workflows) { mutableStateOf(workflows.firstOrNull()?.id) }
    val selectedRecord = workflows.firstOrNull { it.id == selectedId }
    var name by remember(selectedRecord?.id) { mutableStateOf(selectedRecord?.name ?: "New automation") }
    var nodes by remember(selectedRecord?.id, selectedRecord?.steps) {
        mutableStateOf(
            selectedRecord?.let { runCatching { AutomationFlowCodec.decode(it.steps) }.getOrNull()?.nodes }
                ?: listOf(AutomationNode(type = AutomationBlockType.TRIGGER))
        )
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("FLOW EDITOR READY") }
    val validator = remember { AutomationFlowValidator() }
    val currentFlow = AutomationFlow(
        id = selectedRecord?.id ?: "draft-${name.hashCode()}",
        name = name,
        nodes = nodes,
        connections = nodes.zipWithNext().map { (a, b) -> AutomationConnection(a.id, "NEXT", b.id) },
        sourceFormat = "MAINO_FLOW_V1"
    )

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
                Text("Automate .flo: signature/header recognition; block decoding is incremental", color = Color(0xFFE6C27A), fontSize = 11.sp)
                Text("Real device actions: approval-gated and not yet enabled by this editor", color = Color(0xFFE6C27A), fontSize = 11.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) { Text("IMPORT FILE") }
            OutlinedButton(onClick = { onExport(currentFlow) }, modifier = Modifier.weight(1f)) { Text("EXPORT JSON") }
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
                            text = { Text("${type.family}: ${type.displayName}") },
                            onClick = {
                                val config = if (type == AutomationBlockType.LOOP) mapOf("maxIterations" to "3") else emptyMap()
                                nodes = nodes + AutomationNode(type = type, config = config)
                                menuExpanded = false
                                status = "ADDED ${type.name}"
                            }
                        )
                    }
            }
        }
        if (nodes.isEmpty()) Text("No blocks yet. Add a trigger to begin.", color = Color(0xFF91A3AE))
        nodes.forEachIndexed { index, node ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${index + 1}. ${node.type.family}", color = Color(0xFF39D5C8), fontSize = 10.sp)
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
                        AutomationBlockType.WAIT -> "durationMs"
                        AutomationBlockType.SET_VARIABLE -> "value"
                        AutomationBlockType.SHOW_NOTIFICATION, AutomationBlockType.LOG_EVENT -> "message"
                        AutomationBlockType.HTTP_REQUEST -> "url"
                        AutomationBlockType.SHELL_COMMAND -> "command"
                        AutomationBlockType.LOOP -> "maxIterations"
                        AutomationBlockType.BRANCH, AutomationBlockType.CONDITION -> "expression"
                        else -> "filter"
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
                    if (node.type == AutomationBlockType.LOOP) {
                        Text("Maximum iterations: ${node.config["maxIterations"] ?: "3"}", color = Color(0xFF91A3AE), fontSize = 10.sp)
                    }
                    if (node.type == AutomationBlockType.OPAQUE_IMPORTED) {
                        Text("Imported block retained as opaque data. It cannot run or be edited until its source block type is supported.",
                            color = Color(0xFFE6C27A), fontSize = 10.sp)
                    }
                    if (index < nodes.lastIndex) {
                        Text("↓ NEXT → ${nodes[index + 1].title}", color = Color(0xFF82949F), fontSize = 10.sp)
                    }
                    OutlinedButton(onClick = { nodes = nodes.filterNot { it.id == node.id } }) { Text("REMOVE BLOCK") }
                }
            }
        }
        Text("VALIDATION", style = MaterialTheme.typography.titleMedium)
        val validation = validator.validate(currentFlow)
        if (validation.valid) {
            Text("FLOW STRUCTURE VALID", color = Color(0xFF8DE6C5), fontSize = 11.sp)
        } else {
            validation.issues.forEach { issue ->
                Text("${issue.code}: ${issue.message}", color = Color(0xFFE6C27A), fontSize = 10.sp)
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
        Text(status, color = Color(0xFF39D5C8), fontSize = 10.sp)
        Text(
            "The current canvas builds a connected sequential flow. Branch connectors, nested loops, runtime scheduling, full Automate block decoding and MacroDroid backup compatibility are separate development milestones.",
            color = Color(0xFF91A3AE), fontSize = 10.sp
        )
    }
}
