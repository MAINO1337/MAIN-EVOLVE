package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.ui.AutomateThisPanel
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.ui.AutomationStudio
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.WorkflowApprovalRecord
import com.maino.evolve.data.WorkflowExecutionRecord
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationFlowSimulator
import com.maino.evolve.automation.AutomationSimulationResult
import com.maino.evolve.automation.VirtualDeviceState
import com.maino.evolve.engine.WorkflowApprovalEngine
import com.maino.evolve.data.GenomeRecord
import com.maino.evolve.engine.OpportunityEngine
import com.maino.evolve.engine.PatternDetector
import com.maino.evolve.engine.SequencePatternDetector
import com.maino.evolve.engine.HabitDiscoveryEngine
import com.maino.evolve.engine.HabitOpportunityEngine
import com.maino.evolve.terminal.SafeDiagnosticCommand

@Composable
fun EvolveDashboard(
    events: List<DeviceEvent>,
    totalEventCount: Int,
    workflows: List<WorkflowRecord>,
    approvals: List<WorkflowApprovalRecord>,
    executions: List<WorkflowExecutionRecord>,
    genomes: List<GenomeRecord>,
    onEvolve: () -> Unit,
    observationEnabled: Boolean,
    onObservationToggle: (Boolean) -> Unit,
    onCreateWorkflow: () -> Unit,
    onSaveOpportunity: (String, List<String>) -> Unit,
    onClearHistory: () -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onApproveWorkflow: (String) -> Unit,
    onRevokeWorkflow: (String) -> Unit,
    onSaveAutomationFlow: (AutomationFlow) -> Unit,
    onImportAutomationFlow: () -> Unit,
    onExportAutomationFlow: (AutomationFlow) -> Unit,
    onExportAutomateFlo: (AutomationFlow) -> Unit,
    onExportMacroFlow: (AutomationFlow) -> Unit,
    shizukuTerminalState: String,
    terminalOutput: String,
    rishReady: Boolean,
    rishOutput: String,
    onInstallRishScript: () -> Unit,
    onInstallRishDex: () -> Unit,
    onRunRishCommand: (String) -> Unit,
    onRunTerminalCommand: (String) -> Unit,
    onRequestShizukuPermission: () -> Unit
) {
    var showAutomationStudio by remember { mutableStateOf(false) }
    if (showAutomationStudio) {
        AutomationStudio(
            workflows = workflows,
            onSave = onSaveAutomationFlow,
            onImport = onImportAutomationFlow,
            onExport = onExportAutomationFlow,
            onExportMacro = onExportMacroFlow,
            onExportAutomateFlo = onExportAutomateFlo,
            onClose = { showAutomationStudio = false }
        )
        return
    }
    val patterns = remember(events) { PatternDetector().detect(events, minimumOccurrences = 3) }
    val sequences = remember(events) { SequencePatternDetector().detect(events, minimumOccurrences = 2) }
    val habits = remember(events) { HabitDiscoveryEngine().discover(events) }
    val habitProposals = remember(habits) { HabitOpportunityEngine().propose(habits) }
    val opportunities = remember(sequences) { OpportunityEngine().suggest(sequences) }
    val graphSimulator = remember { AutomationFlowSimulator() }
    var graphSimulationResults by remember(workflows) { mutableStateOf(emptyMap<String, AutomationSimulationResult>()) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var pendingApprovalId by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("MAINO EVOLVE", style = MaterialTheme.typography.headlineSmall)
                Text("AUTONOMOUS AUTOMATION LAB", fontSize = 10.sp, color = Color(0xFF7E9AA8))
            }
            Text("● LOCAL", color = Color(0xFF39D5C8), fontSize = 12.sp)
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
            Column(Modifier.padding(14.dp)) {
                Text("EVOLUTION TERMINAL", color = Color(0xFF39D5C8), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Text("> Local database connected", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text(if (observationEnabled) "> Network + power/display observers: foreground service" else "> Network + power/display observers: paused", color = if (observationEnabled) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 12.sp)
                Text("> Sequence learning: local event history", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Workflow storage: local Room database", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Real-world automation: disabled", color = Color(0xFFE6C27A), fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("DEVICE OBSERVATION", color = Color(0xFF39D5C8), fontSize = 12.sp)
                Text(if (observationEnabled) "Foreground observation running; Android/OEM may still stop it" else "Observation paused", color = Color(0xFF91A3AE), fontSize = 11.sp)
            }
            Switch(checked = observationEnabled, onCheckedChange = onObservationToggle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("OBSERVED EVENTS", totalEventCount.toString(), Modifier.weight(1f))
            MetricCard("PATTERNS", patterns.size.toString(), Modifier.weight(1f))
            MetricCard("WORKFLOWS", workflows.size.toString(), Modifier.weight(1f))
        }

        AutomateThisPanel(onSave = onSaveAutomationFlow)

        Text("EXECUTION JOURNAL", style = MaterialTheme.typography.titleMedium)
        Text("Persistent history of approved workflow runs. Duplicate event claims are suppressed.",
            color = Color(0xFF91A3AE), fontSize = 11.sp)
        if (executions.isEmpty()) {
            Text("No automation executions recorded yet.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            LazyColumn(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(executions, key = { it.executionId }) { execution ->
                    val elapsed = execution.finishedAt?.let { ((it - execution.startedAt).coerceAtLeast(0L) / 1000L).toString() + "s" } ?: "in progress"
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(execution.status, color = when (execution.status) {
                                    "COMPLETED" -> Color(0xFF8DE6C5)
                                    "FAILED", "INTERRUPTED" -> Color(0xFFE6C27A)
                                    else -> Color(0xFF64B5F6)
                                }, fontSize = 11.sp)
                                Text(elapsed, color = Color(0xFF82949F), fontSize = 10.sp)
                            }
                            Text("Workflow: ${execution.workflowId.take(12)} · Trigger: ${execution.triggerNodeId.take(18)}",
                                color = Color(0xFFD7E2E8), fontSize = 10.sp)
                            Text("Event: ${execution.eventId.take(24)}", color = Color(0xFF82949F), fontSize = 9.sp)
                            if (execution.outcome.isNotBlank()) {
                                Text(execution.outcome, color = Color(0xFF91A3AE), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        Text("PASSIVE HABIT DISCOVERY", style = MaterialTheme.typography.titleMedium)
        Text("Patterns are inferred from repeated local signals. Purpose is a hypothesis, not an observed fact.",
            color = Color(0xFF91A3AE), fontSize = 11.sp)
        if (habits.isEmpty()) {
            Text("No stable recurring signal clusters yet. Observation can discover patterns without starting Automate This manually.",
                color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            habits.take(4).forEach { habit ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(habit.eventType, color = Color(0xFF39D5C8), fontSize = 13.sp)
                        Text("Observed fact: ${habit.sampleCount} occurrences from ${habit.source}" + if (habit.contextDescription.isNotBlank()) " · ${habit.contextDescription}" else "",
                            color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text("Recurrence estimate: ${habit.recurrenceDescription}.",
                            color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text("Purpose hypothesis: ${habit.purposeHypothesis}",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text("Signal confidence: ${(habit.confidence * 100).toInt()}% · interval variation: ${(habit.intervalVariation * 100).toInt()}%",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text("Discovery only — no action has been authorised or scheduled.",
                            color = Color(0xFFE6C27A), fontSize = 10.sp)
                    }
                }
            }
        }

        Text("AUTONOMOUS AUTOMATION PROPOSALS", style = MaterialTheme.typography.titleMedium)
        Text("These proposals are generated from passive observations. Their only generated action is local event recording; define any additional action yourself in Automation Studio.",
            color = Color(0xFF91A3AE), fontSize = 11.sp)
        if (habitProposals.isEmpty()) {
            Text("No recurring signal currently meets the proposal confidence threshold.",
                color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            habitProposals.take(3).forEach { proposal ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(proposal.title, color = Color(0xFF39D5C8), fontSize = 13.sp)
                        Text("Observed: ${proposal.triggerEventType} · ${proposal.sampleCount} samples · ${proposal.source}",
                            color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text(proposal.evidenceDescription, color = Color(0xFFD7E2E8), fontSize = 10.sp)
                        Text("Purpose hypothesis: ${proposal.purposeHypothesis}",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text("Estimated next occurrence: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(proposal.estimatedNextOccurrence))}",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text("Confidence: ${(proposal.confidence * 100).toInt()}% · review required · no actions authorised",
                            color = Color(0xFFE6C27A), fontSize = 10.sp)
                        OutlinedButton(onClick = {
                            onSaveAutomationFlow(proposal.suggestedFlow)
                        }) { Text("CREATE REVIEW-ONLY AUTOMATION DRAFT") }
                    }
                }
            }
        }

        Text("AUTO-DISCOVERED OPPORTUNITIES", style = MaterialTheme.typography.titleMedium)
        if (opportunities.isEmpty()) {
            Text("No repeatable event sequences yet. The local learner needs more observations.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            opportunities.take(3).forEach { opportunity ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(opportunity.name, color = Color(0xFF39D5C8), fontSize = 13.sp)
                        Text(opportunity.rationale, color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text("Trigger: ${opportunity.trigger} | Confidence: ${(opportunity.confidence * 100).toInt()}%",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        OutlinedButton(onClick = {
                            onSaveOpportunity(opportunity.name, opportunity.steps)
                        }) { Text("SAVE AS DRAFT") }
                    }
                }
            }
        }

        Text("GENOME EVOLUTION", style = MaterialTheme.typography.titleMedium)
        Text("Breed only complete, sandbox-safe candidates. The population is stored locally.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        Button(onClick = onEvolve, enabled = workflows.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text("EVOLVE SAFE POPULATION")
        }
        if (genomes.isEmpty()) {
            Text("No evolved genomes stored yet.", color = Color(0xFF91A3AE), fontSize = 11.sp)
        } else {
            Text("Latest generation: ${genomes.maxOf { it.generation }} | Population records: ${genomes.size}",
                color = Color(0xFF8DE6C5), fontSize = 11.sp)
            genomes.take(3).forEach { genome ->
                Text("GEN ${genome.generation}  FITNESS ${(genome.fitness * 100).toInt()}%  PARENTS ${genome.parentIds}",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
        }

        Text("SHIZUKU TERMINAL", style = MaterialTheme.typography.titleMedium)
        Text("Service: $shizukuTerminalState", color = if (shizukuTerminalState == "READY") Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
        if (shizukuTerminalState == "PERMISSION_REQUIRED") {
            OutlinedButton(onClick = onRequestShizukuPermission) { Text("REQUEST SHIZUKU ACCESS") }
        } else if (shizukuTerminalState == "NOT_RUNNING") {
            Text("Start Shizuku first. EVOLVE cannot silently grant ADB/root privileges.", color = Color(0xFF91A3AE), fontSize = 10.sp)
        }
        Text("Diagnostic commands use Rish through the Shizuku shell. Install both Rish files before running commands.", color = Color(0xFF91A3AE), fontSize = 10.sp)
        Text("RISH TERMINAL", style = MaterialTheme.typography.titleMedium)
        Text(if (rishReady) "Rish files installed" else "Rish requires two files from Shizuku: rish + rish_shizuku.dex",
            color = if (rishReady) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onInstallRishScript, modifier = Modifier.weight(1f)) { Text("INSTALL RISH") }
            OutlinedButton(onClick = onInstallRishDex, modifier = Modifier.weight(1f)) { Text("INSTALL DEX") }
        }
        var rishCommand by remember { mutableStateOf("id") }
        var pendingRishCommand by remember { mutableStateOf<String?>(null) }
        OutlinedTextField(
            value = rishCommand,
            onValueChange = { rishCommand = it.take(2000) },
            label = { Text("Rish shell command") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )
        Button(
            onClick = { pendingRishCommand = rishCommand },
            enabled = rishReady && shizukuTerminalState == "READY" && rishCommand.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN RISH COMMAND") }
        if (pendingRishCommand != null) {
            AlertDialog(
                onDismissRequest = { pendingRishCommand = null },
                title = { Text("Run privileged shell command?") },
                text = { Text("This command will run through Rish using the current Shizuku privilege level. Review it carefully:\\n" + pendingRishCommand) },
                confirmButton = {
                    TextButton(onClick = {
                        val command = pendingRishCommand.orEmpty()
                        pendingRishCommand = null
                        onRunRishCommand(command)
                    }) { Text("RUN") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRishCommand = null }) { Text("CANCEL") }
                }
            )
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1117))) {
            Text(rishOutput, modifier = Modifier.fillMaxWidth().padding(10.dp), color = Color(0xFF8DE6C5), fontSize = 10.sp)
        }
        var commandMenuExpanded by remember { mutableStateOf(false) }
        var selectedCommand by remember { mutableStateOf(SafeDiagnosticCommand.IDENTITY) }
        var terminalCommand by remember { mutableStateOf("id") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(selectedCommand.description, color = Color(0xFFD7E2E8), fontSize = 11.sp)
            Box {
                OutlinedButton(onClick = { commandMenuExpanded = true }) { Text("COMMAND") }
                DropdownMenu(expanded = commandMenuExpanded, onDismissRequest = { commandMenuExpanded = false }) {
                    SafeDiagnosticCommand.entries.forEach { command ->
                        DropdownMenuItem(
                            text = { Text(command.description) },
                            onClick = { selectedCommand = command; terminalCommand = command.command; commandMenuExpanded = false }
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = terminalCommand,
            onValueChange = { terminalCommand = it.take(160) },
            label = { Text("Read-only shell command") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Button(
            onClick = { onRunTerminalCommand(terminalCommand) },
            enabled = shizukuTerminalState == "READY" && rishReady,
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN COMMAND THROUGH SHIZUKU") }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1117))) {
            Text(terminalOutput, modifier = Modifier.fillMaxWidth().padding(10.dp), color = Color(0xFF8DE6C5), fontSize = 10.sp)
        }

        Text("WORKFLOW LAB", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { showAutomationStudio = true }, modifier = Modifier.fillMaxWidth()) {
            Text("OPEN AUTOMATION STUDIO")
        }
        Text("Drafts are stored locally and never executed.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        Button(onClick = onCreateWorkflow, modifier = Modifier.fillMaxWidth()) {
            Text("GENERATE STARTER WORKFLOW")
        }
        if (workflows.isEmpty()) {
            Text("No saved workflows yet.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            LazyColumn(Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(workflows, key = { it.id }) { workflow ->
                    val flow = remember(workflow.id, workflow.steps) {
                        runCatching { AutomationFlowCodec.decode(workflow.steps).copy(id = workflow.id) }.getOrNull()
                    }
                    val trigger = flow?.nodes?.firstOrNull { it.type.family == "TRIGGER" }
                    val triggerKey = trigger?.let {
                        it.config["event"] ?: it.config["eventType"] ?: it.config["event_type"] ?: it.config["filter"] ?: it.type.name
                    } ?: "UNRESOLVED"
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(workflow.name, color = Color(0xFF39D5C8), fontSize = 13.sp)
                                Text(workflow.status, color = Color(0xFF91A3AE), fontSize = 10.sp)
                            }
                            Text("NATIVE FLOW GRAPH · ${flow?.nodes?.size ?: 0} BLOCKS · ${flow?.connections?.size ?: 0} CONNECTORS",
                                color = Color(0xFF64B5F6), fontSize = 10.sp)
                            if (flow == null) {
                                Text("BLOCKED: workflow could not be decoded. No text-only simulation fallback is allowed.",
                                    color = Color(0xFFE6C27A), fontSize = 10.sp)
                            } else {
                                flow.nodes.forEachIndexed { index, node ->
                                    val restricted = node.type.name in setOf("OPAQUE_IMPORTED", "OPEN_APP", "HTTP_REQUEST", "SHELL_COMMAND", "SHOW_NOTIFICATION", "ACTION")
                                    Text("${index + 1}. [${node.type.name}] ${node.title}",
                                        color = if (restricted) Color(0xFFE6C27A) else Color(0xFF8DE6C5),
                                        fontSize = 11.sp)
                                }
                                flow.connections.forEach { edge ->
                                    Text("${edge.fromNodeId} --${edge.fromPort}--> ${edge.toNodeId}",
                                        color = Color(0xFF82949F), fontSize = 9.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        graphSimulationResults = graphSimulationResults + (workflow.id to
                                            graphSimulator.run(flow, triggerKey, VirtualDeviceState()))
                                    },
                                    enabled = trigger != null
                                ) { Text("SIMULATE NATIVE GRAPH") }
                            }
                            graphSimulationResults[workflow.id]?.let { result ->
                                Text(if (result.completed) "GRAPH SIMULATION PASSED" else "GRAPH SIMULATION BLOCKED",
                                    color = if (result.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
                                result.trace.forEach { line ->
                                    Text(line, color = Color(0xFF91A3AE), fontSize = 10.sp)
                                }
                                result.blockedReason?.let { Text(it, color = Color(0xFFE6C27A), fontSize = 10.sp) }
                            }
                            val approval = approvals.firstOrNull { it.workflowId == workflow.id && it.status == "ACTIVE" }
                            val approvalAssessment = remember(workflow.steps) {
                                runCatching {
                                    WorkflowApprovalEngine().assess(AutomationFlowCodec.decode(workflow.steps))
                                }.getOrNull()
                            }
                            if (approval != null && workflow.status == "APPROVED") {
                                Text("APPROVED SCOPE: ${approval.scopeFingerprint.take(16)}…",
                                    color = Color(0xFF8DE6C5), fontSize = 10.sp)
                                OutlinedButton(onClick = { onRevokeWorkflow(workflow.id) }) {
                                    Text("REVOKE APPROVAL")
                                }
                            } else {
                                if (approvalAssessment?.approvable == false) {
                                    Text("Approval blocked: " + approvalAssessment.blockedReasons.take(2).joinToString(" · "),
                                        color = Color(0xFFE6C27A), fontSize = 10.sp)
                                }
                                OutlinedButton(
                                    onClick = { pendingApprovalId = workflow.id },
                                    enabled = approvalAssessment?.approvable == true
                                ) { Text("REVIEW & APPROVE EXACT SCOPE") }
                            }
                            OutlinedButton(onClick = { onDeleteWorkflow(workflow.id) }) { Text("DELETE DRAFT") }
                        }
                    }
                }
            }
        }

        pendingApprovalId?.let { workflowId ->
            val workflow = workflows.firstOrNull { it.id == workflowId }
            AlertDialog(
                onDismissRequest = { pendingApprovalId = null },
                title = { Text("Approve this exact automation?") },
                text = {
                    Text(
                        "This records your approval for the current workflow definition only. " +
                            "Any edit changes its fingerprint and invalidates this approval. " +
                            "This build still does not execute device actions.\n\n" +
                            "Workflow: ${workflow?.name ?: "Unavailable"}"
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingApprovalId = null
                            onApproveWorkflow(workflowId)
                        },
                        enabled = workflow != null
                    ) { Text("APPROVE EXACT SCOPE") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingApprovalId = null }) { Text("CANCEL") }
                }
            )
        }

        Text("DISCOVERED EVENT TYPES", style = MaterialTheme.typography.titleMedium)
        if (patterns.isEmpty()) {
            Text("No event type has repeated three times yet.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            patterns.take(3).forEach { pattern ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(pattern.key, color = Color(0xFF39D5C8), fontSize = 12.sp)
                        Text(pattern.description, color = Color(0xFFD7E2E8), fontSize = 13.sp)
                        Text("Confidence: " + (pattern.confidence * 100).toInt() + "%", color = Color(0xFF82949F), fontSize = 10.sp)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("RECENT OBSERVATIONS", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { showClearConfirmation = true }) { Text("CLEAR HISTORY") }
        }
        if (showClearConfirmation) {
            AlertDialog(
                onDismissRequest = { showClearConfirmation = false },
                title = { Text("Clear local observation history?") },
                text = { Text("This permanently deletes stored device events. Observation will be paused until you turn it back on.") },
                confirmButton = {
                    TextButton(onClick = {
                        showClearConfirmation = false
                        onClearHistory()
                    }) { Text("CLEAR") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirmation = false }) { Text("CANCEL") }
                }
            )
        }
        if (events.isEmpty()) {
            Text("No device events recorded yet. Enable observation and, separately, the accessibility permission for structural UI signals.", color = Color(0xFF91A3AE))
        } else {
            events.take(30).forEach { event ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(event.type, color = Color(0xFF39D5C8), fontSize = 12.sp)
                        Text(event.summary, color = Color(0xFFD7E2E8), fontSize = 13.sp)
                        Text(event.source, color = Color(0xFF82949F), fontSize = 10.sp)
                    }
                }
            }
            Text("Showing the latest 30 of up to 100 loaded events.", color = Color(0xFF82949F), fontSize = 10.sp)
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Color(0xFF82949F), fontSize = 9.sp)
            Text(value, style = MaterialTheme.typography.headlineMedium)
        }
    }
}
