package com.maino.evolve.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.AutonomousActionRecord

@Composable
fun AutonomousHandbook(
    workflows: List<WorkflowRecord>,
    actions: List<AutonomousActionRecord>,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDeleteAction: (String) -> Unit,
    onClose: () -> Unit
) {
    var deleteTarget by remember { mutableStateOf<WorkflowRecord?>(null) }
    Column(
        Modifier.background(Brush.linearGradient(listOf(Color(0xFF090B25), Color(0xFF17143A), Color(0xFF101F3D))))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("AUTONOMOUS HANDBOOK", color = Color(0xFFECE9FF), fontSize = 19.sp)
                Text("SAVED AUTOMATIONS • ACTION HISTORY", color = Color(0xFF9D91D8), fontSize = 9.sp)
            }
            TextButton(onClick = onClose) { Text("CLOSE", color = Color(0xFFD6C8FF)) }
        }
        Text(
            "${workflows.size} saved automation records",
            color = Color(0xFF8DE6C5), fontSize = 11.sp
        )
        Text("AUTONOMOUS ACTION LEDGER", color = Color(0xFF9FE6D9), fontSize = 11.sp)
        if (actions.isEmpty()) {
            Text("No autonomous actions have been executed and recorded yet.", color = Color(0xFFB9B0D8), fontSize = 10.sp)
        } else {
            actions.forEach { action ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0x553E4775))) {
                    Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(action.title, color = Color(0xFFEDEAFF), fontSize = 11.sp)
                            Text(action.status, color = when (action.status) {
                                "COMPLETE" -> Color(0xFF8DE6C5)
                                "FAILED" -> Color(0xFFFFA5B7)
                                "RUNNING" -> Color(0xFFE6D08A)
                                else -> Color(0xFFB9B0D8)
                            }, fontSize = 8.sp)
                        }
                        Text(action.detail, color = Color(0xFFBDB9D9), fontSize = 9.sp)
                        Text(action.actionType, color = Color(0xFF9FE6D9), fontSize = 8.sp)
                        TextButton(onClick = { onDeleteAction(action.id) }) {
                            Text("REMOVE HISTORY ENTRY", color = Color(0xFFD6C8FF), fontSize = 8.sp)
                        }
                    }
                }
            }
        }
        Text("SAVED AUTOMATIONS", color = Color(0xFF9FE6D9), fontSize = 11.sp)
        if (workflows.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0x442C2A55))) {
                Text("Your handbook is empty. Automations created by the Copilot or in Studio will appear here.",
                    Modifier.padding(16.dp), color = Color(0xFFD7D2EF), fontSize = 12.sp)
            }
        }
        workflows.sortedByDescending { it.createdAt }.forEach { record ->
            val flow = remember(record.id, record.steps) {
                runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull()
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0x66312B60))) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(record.name, color = Color(0xFFF0EDFF), fontSize = 14.sp)
                            Text(
                                "${record.status} • ${flow?.nodes?.size ?: record.steps.lineSequence().count()} actions/steps",
                                color = Color(0xFFB9B0E8), fontSize = 9.sp
                            )
                        }
                        Text("●", color = when (record.status.uppercase()) {
                            "ACTIVE", "RUNNING" -> Color(0xFF78E5C4)
                            "FAILED", "ATTENTION" -> Color(0xFFFFA5B7)
                            else -> Color(0xFFE6D08A)
                        })
                    }
                    if (flow == null) {
                        ActionSnapshotCard(title = "Legacy or imported workflow", detail = "Open to inspect and convert its steps.", marker = "FILE")
                    } else if (flow.nodes.isEmpty()) {
                        ActionSnapshotCard(title = "No decoded actions", detail = "Open the editor to inspect this automation.", marker = "EMPTY")
                    } else {
                        flow.nodes.forEachIndexed { index, node ->
                            ActionSnapshotCard(
                                title = "${index + 1}. ${node.type.displayName}",
                                detail = node.config.entries.take(2).joinToString(" • ") { "${it.key}: ${it.value}" }
                                    .ifBlank { node.title },
                                marker = node.type.family
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onEdit(record.id) }, modifier = Modifier.weight(1f)) {
                            Text("EDIT AUTOMATION", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = { deleteTarget = record }, modifier = Modifier.weight(1f)) {
                            Text("DELETE", fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete automation?") },
            text = { Text("\"${target.name}\" will be removed from this device's handbook. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(target.id)
                    deleteTarget = null
                }) { Text("DELETE") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("CANCEL") }
            }
        )
    }
}

@Composable
fun ActionSnapshotCard(title: String, detail: String, marker: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0x553E4775))) {
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(
                Modifier.background(Color(0x557D79B8)).padding(horizontal = 9.dp, vertical = 12.dp)
            ) {
                Text(marker.take(7).uppercase(), color = Color(0xFFE8DFFF), fontSize = 8.sp)
                Text("◈", color = Color(0xFF9FE6D9), fontSize = 20.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Color(0xFFEDEAFF), fontSize = 11.sp)
                Text(detail, color = Color(0xFFBDB9D9), fontSize = 9.sp)
                Text("VISUAL ACTION PREVIEW", color = Color(0xFF9DE2D5), fontSize = 7.sp)
            }
        }
    }
}
