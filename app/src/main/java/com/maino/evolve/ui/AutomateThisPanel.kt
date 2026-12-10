package com.maino.evolve.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automate.AutomateThisInference
import com.maino.evolve.automate.AutomateThisReview
import com.maino.evolve.automate.AutomateThisStore
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode

@Composable
fun AutomateThisPanel(onSave: (AutomationFlow) -> Unit) {
    val context = LocalContext.current
    var accessibilityEnabled by remember { mutableStateOf(AutomateThisStore.isAccessibilityEnabled(context)) }
    var capturing by remember { mutableStateOf(AutomateThisStore.isSessionActive(context)) }
    var review by remember { mutableStateOf<AutomateThisReview?>(null) }
    var taskTitle by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("") }
    var showPrivacy by remember { mutableStateOf(false) }
    var passiveEnabled by remember { mutableStateOf(AutomateThisStore.isPassiveLearningEnabled(context)) }
    var passiveCount by remember { mutableStateOf(AutomateThisStore.passiveObservationCount(context)) }
    var showDeletePassive by remember { mutableStateOf(false) }
    var retentionMenu by remember { mutableStateOf(false) }
    var retentionDays by remember { mutableStateOf(AutomateThisStore.retentionDays(context)) }
    var passiveMatches by remember { mutableStateOf(AutomateThisStore.passiveMatches(context)) }

    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AUTOMATE THIS", color = Color(0xFF39D5C8), style = MaterialTheme.typography.titleMedium)
            Text("Demonstrate a task once. MAINO EVOLVE records the sequence, studies context, then explains its interpretation for your review.",
                color = Color(0xFFD7E2E8), fontSize = 12.sp)
            Text(
                if (accessibilityEnabled) "OBSERVATION SERVICE: ENABLED" else "OBSERVATION SERVICE: NOT ENABLED",
                color = if (accessibilityEnabled) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 10.sp
            )
            if (!accessibilityEnabled) {
                Text("Android requires you to enable the MAINO EVOLVE accessibility service manually. It is used only during a session you start.",
                    color = Color(0xFF91A3AE), fontSize = 11.sp)
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, modifier = Modifier.fillMaxWidth()) { Text("OPEN ACCESSIBILITY SETTINGS") }
                TextButton(onClick = { accessibilityEnabled = AutomateThisStore.isAccessibilityEnabled(context) }) {
                    Text("REFRESH PERMISSION STATUS")
                }
            } else if (!capturing) {
                Button(onClick = {
                    AutomateThisStore.startSession(context)
                    capturing = true
                    review = null
                }, modifier = Modifier.fillMaxWidth()) { Text("▶ START AUTOMATE THIS") }
            } else {
                Text("SESSION ACTIVE — perform the task normally. Do not enter passwords or sensitive information during capture.",
                    color = Color(0xFFE6C27A), fontSize = 11.sp)
                Button(onClick = {
                    val session = AutomateThisStore.finishSession(context)
                    capturing = false
                    val fingerprint = AutomateThisInference.fingerprint(session.observations)
                    val previous = AutomateThisStore.matchingHistoryCount(context, fingerprint)
                        .filter { it < session.startedAt }
                    review = AutomateThisInference.review(session.observations, previous)
                    taskTitle = review?.titleSuggestion.orEmpty()
                    purpose = review?.purposeHypothesis.orEmpty()
                }, modifier = Modifier.fillMaxWidth()) { Text("■ END TASK & REVIEW") }
            }
            if (review != null) {
                val result = review!!
                Text("WHAT I OBSERVED", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("${result.observationCount} structural UI events across ${result.observedApps.size} app(s). No typed text or screenshots were collected.",
                    color = Color(0xFF91A3AE), fontSize = 11.sp)
                OutlinedTextField(
                    value = taskTitle,
                    onValueChange = { taskTitle = it.take(80) },
                    label = { Text("Task name — edit if needed") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it.take(300) },
                    label = { Text("Why I think you performed it — edit/correct") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Text("Purpose confidence: ${(result.purposeConfidence * 100).toInt()}% — hypothesis only",
                    color = Color(0xFFE6C27A), fontSize = 10.sp)
                Text("WHEN WILL IT HAPPEN AGAIN?", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text(result.recurrenceHypothesis, color = Color(0xFFD7E2E8), fontSize = 11.sp)
                Text("OBSERVED SEQUENCE", color = Color(0xFF39D5C8), fontSize = 11.sp)
                result.steps.take(20).forEachIndexed { index, step ->
                    Text("${index + 1}. $step", color = Color(0xFFD7E2E8), fontSize = 10.sp)
                }
                Text("Confirming creates a reviewable draft only. Replaying taps and running actions are not enabled yet.",
                    color = Color(0xFFE6C27A), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val nodes = mutableListOf(
                                AutomationNode(
                                    type = AutomationBlockType.TRIGGER,
                                    title = "Observed task trigger — needs configuration",
                                    config = mapOf(
                                        "source" to "AUTOMATE_THIS",
                                        "purpose" to purpose,
                                        "recurrenceHypothesis" to result.recurrenceHypothesis,
                                        "fingerprint" to result.fingerprint,
                                        "executionStatus" to "REVIEW_ONLY_NOT_EXECUTABLE"
                                    )
                                )
                            )
                            result.steps.forEachIndexed { index, step ->
                                nodes += AutomationNode(
                                    type = AutomationBlockType.ACTION,
                                    title = "Observed step ${index + 1}",
                                    config = mapOf("observedDescription" to step, "executionStatus" to "NOT_IMPLEMENTED")
                                )
                            }
                            val connections = nodes.zipWithNext().map { (from, to) ->
                                AutomationConnection(from.id, "NEXT", to.id)
                            }
                            onSave(
                                AutomationFlow(
                                    name = taskTitle.ifBlank { result.titleSuggestion },
                                    nodes = nodes,
                                    connections = connections,
                                    constraints = listOf("Created from Automate This observation; user reviewed.", "Not executable until each step is mapped to a supported action."),
                                    sourceFormat = "MAINO_AUTOMATE_THIS_DRAFT_V1"
                                )
                            )
                            review = null
                        },
                        enabled = taskTitle.isNotBlank() && result.observationCount > 0,
                        modifier = Modifier.weight(1f)
                    ) { Text("CONFIRM & CREATE DRAFT") }
                    OutlinedButton(onClick = { review = null }, modifier = Modifier.weight(1f)) { Text("DISCARD") }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("PASSIVE RECURRENCE LEARNING", color = Color(0xFF39D5C8), fontSize = 11.sp)
                    Text("Optional: recognise repeated task patterns while you use your phone. It records only the same structural metadata, not screen text or screenshots.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                }
                Switch(checked = passiveEnabled, onCheckedChange = { enabled ->
                    AutomateThisStore.setPassiveLearningEnabled(context, enabled)
                    passiveEnabled = enabled
                    passiveCount = AutomateThisStore.passiveObservationCount(context)
                }, enabled = accessibilityEnabled)
            }
            Text("Passive metadata stored: $passiveCount events · maximum: 1,000 events", color = Color(0xFF91A3AE), fontSize = 10.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("DATA RETENTION: $retentionDays DAYS", color = Color(0xFF91A3AE), fontSize = 10.sp)
                Box {
                    TextButton(onClick = { retentionMenu = true }) { Text("CHANGE") }
                    DropdownMenu(expanded = retentionMenu, onDismissRequest = { retentionMenu = false }) {
                        listOf(1, 7, 14, 30).forEach { days ->
                            DropdownMenuItem(text = { Text("$days days") }, onClick = {
                                AutomateThisStore.setRetentionDays(context, days)
                                retentionDays = days
                                passiveCount = AutomateThisStore.passiveObservationCount(context)
                                passiveMatches = AutomateThisStore.passiveMatches(context)
                                retentionMenu = false
                            })
                        }
                    }
                }
            }
            Text("MATCHED TASK RECURRENCES: ${passiveMatches.size}", color = Color(0xFF39D5C8), fontSize = 11.sp)
            passiveMatches.firstOrNull()?.let { match ->
                Text("Latest exact sequence match: ${match.appPackage.substringAfterLast('.')} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(match.timestamp))}", color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
            Text("A match requires the same app, event type and UI-control identifier in the demonstrated order. Up to 2 unrelated events may occur between steps; adjacent matched steps must be within 30 seconds. The newest event must match the final step. This is a recurrence signal, not proof of intent.", color = Color(0xFF91A3AE), fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    passiveCount = AutomateThisStore.passiveObservationCount(context)
                    passiveMatches = AutomateThisStore.passiveMatches(context)
                }, modifier = Modifier.weight(1f)) { Text("REFRESH") }
                OutlinedButton(onClick = { showDeletePassive = true }, modifier = Modifier.weight(1f)) { Text("DELETE PASSIVE DATA") }
                TextButton(onClick = { showPrivacy = true }) { Text("PRIVACY DETAILS") }
            }
        }
    }
    if (showDeletePassive) {
        AlertDialog(
            onDismissRequest = { showDeletePassive = false },
            title = { Text("Delete passive learning data?") },
            text = { Text("This deletes stored passive UI metadata and learned demonstration fingerprints. It does not delete saved automation drafts.") },
            confirmButton = { TextButton(onClick = {
                AutomateThisStore.clearPassiveHistory(context)
                passiveCount = 0
                passiveMatches = emptyList()
                showDeletePassive = false
            }) { Text("DELETE") } },
            dismissButton = { TextButton(onClick = { showDeletePassive = false }) { Text("CANCEL") } }
        )
    }
    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text("Automate This privacy") },
            text = { Text("During a session you explicitly start, the accessibility service records app package names, screen transitions, UI control class names and resource IDs. It does not read typed text, passwords, clipboard contents, screenshots or message contents. Capture stops when you end the session. If you separately enable passive recurrence learning, structural metadata collection continues while the accessibility service is enabled, until you switch it off. Passive data is kept for up to ${AutomateThisStore.retentionDays(context)} days (maximum 1,000 events). A saved demonstration is matched against the trailing passive event sequence using exact app, event-type and UI-control metadata; a match is not proof of intent and never launches an automation. Passive data can be deleted here. Android accessibility access must be enabled by you in Settings.") },
            confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text("CLOSE") } }
        )
    }
}
