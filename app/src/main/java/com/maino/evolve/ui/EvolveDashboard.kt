package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.ui.AutomationStudio
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.AutonomousActionRecord
import com.maino.evolve.data.GenomeRecord
import com.maino.evolve.engine.PatternDetector
import com.maino.evolve.engine.SandboxSimulator
import com.maino.evolve.engine.SimulationResult
import com.maino.evolve.engine.WorkflowCandidate
import com.maino.evolve.engine.AutomateThisLearningEngine
import com.maino.evolve.engine.AutomateThisLearningReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.maino.evolve.engine.WorkflowSafetyGate
import com.maino.evolve.terminal.SafeDiagnosticCommand
import com.maino.evolve.optimizer.DeviceHealthSnapshot
import com.maino.evolve.optimizer.OptimizationPreference
import com.maino.evolve.storage.StorageScanResult

@Composable
fun EvolveDashboard(
    events: List<DeviceEvent>,
    learningEvents: List<DeviceEvent>,
    totalEventCount: Int,
    workflows: List<WorkflowRecord>,
    autonomousActions: List<AutonomousActionRecord>,
    genomes: List<GenomeRecord>,
    onEvolve: () -> Unit,
    observationEnabled: Boolean,
    onObservationToggle: (Boolean) -> Unit,
    appUsageAccessGranted: Boolean,
    onEnableAppAwareness: () -> Unit,
    optimizerSnapshot: DeviceHealthSnapshot?,
    optimizerPreferences: List<OptimizationPreference>,
    onOptimizerPreferenceChanged: (OptimizationPreference) -> Unit,
    onOpenOptimizerSettings: (String) -> Unit,
    writeSettingsAccessGranted: Boolean,
    onRequestWriteSettings: () -> Unit,
    onApplyScreenTimeout: () -> Unit,
    storageAudit: StorageScanResult?,
    storageAuditStatus: String,
    storageScanning: Boolean,
    onScanSharedMedia: () -> Unit,
    onCancelStorageScan: () -> Unit,
    onSelectStorageFolder: () -> Unit,
    onDeleteMediaDuplicates: (List<String>) -> Unit,
    onCreateWorkflow: () -> Unit,
    onSaveOpportunity: (String, List<String>) -> Unit,
    onClearHistory: () -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onDeleteAutonomousAction: (String) -> Unit,
    onSaveAutomationFlow: (AutomationFlow) -> Unit,
    onImportAutomationFlow: () -> Unit,
    onExportAutomationFlow: (AutomationFlow) -> Unit,
    onExportMacroFlow: (AutomationFlow) -> Unit,
    shizukuTerminalState: String,
    terminalOutput: String,
    rishReady: Boolean,
    rishOutput: String,
    onInstallRishScript: () -> Unit,
    onInstallRishDex: () -> Unit,
    onRunRishCommand: (String) -> Unit,
    onRunTerminalCommand: (String) -> Unit,
    onRunAllDiagnostics: () -> Unit,
    onRequestShizukuPermission: () -> Unit
) {
    var showAutomationStudio by remember { mutableStateOf(false) }
    var showSmartMaps by remember { mutableStateOf(false) }
    var showAutonomousHandbook by remember { mutableStateOf(false) }
    var selectedHandbookWorkflowId by remember { mutableStateOf<String?>(null) }
    if (showSmartMaps) {
        SmartMapScreen(onClose = { showSmartMaps = false })
        return
    }
    if (showAutonomousHandbook) {
        AutonomousHandbook(
            workflows = workflows,
            actions = autonomousActions,
            onEdit = { id ->
                selectedHandbookWorkflowId = id
                showAutonomousHandbook = false
                showAutomationStudio = true
            },
            onDelete = onDeleteWorkflow,
            onDeleteAction = onDeleteAutonomousAction,
            onClose = { showAutonomousHandbook = false }
        )
        return
    }
    if (showAutomationStudio) {
        AutomationStudio(
            workflows = workflows,
            onSave = onSaveAutomationFlow,
            onImport = onImportAutomationFlow,
            onExport = onExportAutomationFlow,
            onExportMacro = onExportMacroFlow,
            onClose = { showAutomationStudio = false },
            initialSelectedWorkflowId = selectedHandbookWorkflowId
        )
        return
    }
    val initialLearningReport = remember {
        AutomateThisLearningReport(0, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
    var learningReport by remember { mutableStateOf(initialLearningReport) }
    LaunchedEffect(learningEvents) {
        learningReport = withContext(Dispatchers.Default) {
            AutomateThisLearningEngine().analyse(learningEvents)
        }
    }
    val patterns = remember(learningEvents) { PatternDetector().detect(learningEvents, minimumOccurrences = 3) }
    val opportunities = learningReport.draftOpportunities
    val safetyGate = remember { WorkflowSafetyGate() }
    val simulator = remember { SandboxSimulator(safetyGate) }
    var simulationResults by remember(workflows) { mutableStateOf(emptyMap<String, SimulationResult>()) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var showLearningDetails by remember { mutableStateOf(false) }
    var showTerminalTools by remember { mutableStateOf(false) }
    var showWorkflowLab by remember { mutableStateOf(false) }
    var showObservationHistory by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFF090B25), Color(0xFF17143A), Color(0xFF101F3D))))
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CopilotHomePanel(
            observationEnabled = observationEnabled,
            onObservationToggle = onObservationToggle,
            appUsageAccessGranted = appUsageAccessGranted,
            onEnableAppAwareness = onEnableAppAwareness,
            workflowCount = workflows.size,
            patternCount = patterns.size,
            onOpenStudio = { selectedHandbookWorkflowId = null; showAutomationStudio = true },
            onEvolve = onEvolve
        )
        PhoneOptimizerPanel(
            snapshot = optimizerSnapshot,
            preferences = optimizerPreferences,
            onPreferenceChanged = onOptimizerPreferenceChanged,
            onOpenSettings = onOpenOptimizerSettings,
            writeSettingsAccessGranted = writeSettingsAccessGranted,
            onRequestWriteSettings = onRequestWriteSettings,
            onApplyScreenTimeout = onApplyScreenTimeout
        )
        StorageAuditPanel(
            result = storageAudit,
            status = storageAuditStatus,
            scanning = storageScanning,
            onScanSharedMedia = onScanSharedMedia,
            onCancelScan = onCancelStorageScan,
            onSelectFolder = onSelectStorageFolder,
            onDeleteMediaDuplicates = onDeleteMediaDuplicates
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = { showLearningDetails = !showLearningDetails }) {
                Text(if (showLearningDetails) "CLOSE" else "LEARN", color = Color(0xFFD6C8FF), fontSize = 9.sp)
            }
            TextButton(onClick = { showTerminalTools = !showTerminalTools }) {
                Text(if (showTerminalTools) "CLOSE" else "TERMINAL", color = Color(0xFFD6C8FF), fontSize = 9.sp)
            }
            TextButton(onClick = { showWorkflowLab = !showWorkflowLab }) {
                Text(if (showWorkflowLab) "CLOSE" else "FLOWS", color = Color(0xFFD6C8FF), fontSize = 9.sp)
            }
            TextButton(onClick = { showObservationHistory = !showObservationHistory }) {
                Text(if (showObservationHistory) "CLOSE" else "LOG", color = Color(0xFFD6C8FF), fontSize = 9.sp)
            }
            TextButton(onClick = { showAutonomousHandbook = true }) {
                Text("HANDBOOK", color = Color(0xFF9FE6D9), fontSize = 9.sp)
            }
            TextButton(onClick = { showSmartMaps = true }) {
                Text("MAPS", color = Color(0xFF9FE6D9), fontSize = 9.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("OBSERVED EVENTS", totalEventCount.toString(), Modifier.weight(1f))
            MetricCard("PATTERNS", patterns.size.toString(), Modifier.weight(1f))
            MetricCard("WORKFLOWS", workflows.size.toString(), Modifier.weight(1f))
        }

        if (showLearningDetails) {
        Text("AUTOMATE THIS — LEARNING INTELLIGENCE", style = MaterialTheme.typography.titleMedium)
        Text("Analysed ${learningReport.analysedEventCount} stored events | Reconstructed sessions: ${learningReport.taskSessions.size}", color = Color(0xFF91A3AE), fontSize = 11.sp)
        if (learningReport.recurrencePredictions.isNotEmpty()) {
            Text("RECURRENCE SIGNALS", color = Color(0xFF39D5C8), fontSize = 11.sp)
            learningReport.recurrencePredictions.take(3).forEach { prediction ->
                Text("${prediction.eventType}: median interval ${prediction.medianIntervalMillis / 60000L} min | heuristic confidence ${(prediction.confidence * 100).toInt()}%", color = Color(0xFFD7E2E8), fontSize = 11.sp)
            }
        }
        if (learningReport.recurringTaskPatterns.isNotEmpty()) {
            Text("REPEATING TASK SHAPES", color = Color(0xFF39D5C8), fontSize = 11.sp)
            learningReport.recurringTaskPatterns.take(3).forEach { pattern ->
                Text("${pattern.eventSignature.replace("|", " + ")} | ${pattern.sessionCount} sessions",
                    color = Color(0xFFD7E2E8), fontSize = 11.sp)
                Text("Typical interval: ${pattern.medianIntervalMillis / 3_600_000L} h | next estimated: ${formatLearningTimestamp(pattern.nextExpectedTimestamp)}",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
                Text("Evidence score: ${(pattern.heuristicEvidenceScore * 100).toInt()}% | purpose not established",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
        }
        if (learningReport.activityHypotheses.isNotEmpty()) {
            Text("OBSERVED ACTIVITY CLASSES", color = Color(0xFF39D5C8), fontSize = 11.sp)
            learningReport.activityHypotheses.take(4).forEach { hypothesis ->
                Text("${hypothesis.activityClass} | evidence score ${(hypothesis.heuristicEvidenceScore * 100).toInt()}% | ${hypothesis.supportingEventCount} signals",
                    color = Color(0xFFD7E2E8), fontSize = 11.sp)
                Text(hypothesis.explanation + " User purpose: not established.",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
        }
        if (learningReport.taskSessions.isNotEmpty()) {
            Text("LATEST RECONSTRUCTED SESSIONS", color = Color(0xFF39D5C8), fontSize = 11.sp)
            learningReport.taskSessions.takeLast(3).reversed().forEach { session ->
                Text("${session.eventTypes.joinToString(" → ")} | ${session.events.size} signals | context: ${session.contextFingerprint.ifBlank { "none" }}", color = Color(0xFFD7E2E8), fontSize = 10.sp)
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

        }

        if (showTerminalTools) {
        Text("SHIZUKU TERMINAL", style = MaterialTheme.typography.titleMedium)
        Button(
            onClick = onRunAllDiagnostics,
            enabled = shizukuTerminalState == "READY" && rishReady,
            modifier = Modifier.fillMaxWidth()
        ) { Text("RUN ALL SAFE DIAGNOSTICS") }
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

        }

        if (showWorkflowLab) {
        Text("WORKFLOW LAB", style = MaterialTheme.typography.titleMedium)
        Text("Build, import, inspect and export automation flows. Drafts are stored locally and never executed.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        OutlinedButton(
            onClick = { showAutomationStudio = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("OPEN AUTOMATION STUDIO")
        }
        Button(onClick = onCreateWorkflow, modifier = Modifier.fillMaxWidth()) {
            Text("GENERATE STARTER WORKFLOW")
        }
        if (workflows.isEmpty()) {
            Text("No saved workflows yet.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            LazyColumn(Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(workflows, key = { it.id }) { workflow ->
                    val steps = workflow.steps.lines()
                    val rejected = steps.map { safetyGate.evaluate(it) }.firstOrNull { !it.allowedInSandbox }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(workflow.name, color = Color(0xFF39D5C8), fontSize = 13.sp)
                                Text(workflow.status, color = Color(0xFF91A3AE), fontSize = 10.sp)
                            }
                            steps.forEach { step ->
                                val decision = safetyGate.evaluate(step)
                                Text(
                                    (if (decision.allowedInSandbox) "[SAFE] " else "[BLOCKED] ") + step,
                                    color = if (decision.allowedInSandbox) Color(0xFF8DE6C5) else Color(0xFFE6C27A),
                                    fontSize = 11.sp
                                )
                            }
                            if (rejected != null) Text(rejected.reason, color = Color(0xFFE6C27A), fontSize = 10.sp)
                            OutlinedButton(onClick = {
                                val trigger = steps.firstOrNull()?.removePrefix("TRIGGER:") ?: ""
                                simulationResults = simulationResults + (workflow.id to simulator.run(
                                    WorkflowCandidate(workflow.id, workflow.name, steps, 0),
                                    trigger
                                ))
                            }) { Text("RUN VIRTUAL SIMULATION") }
                            simulationResults[workflow.id]?.let { result ->
                                Text(if (result.completed) "SIMULATION PASSED" else "SIMULATION BLOCKED",
                                    color = if (result.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 11.sp)
                                result.trace.forEach { line ->
                                    Text(line, color = Color(0xFF91A3AE), fontSize = 10.sp)
                                }
                            }
                            OutlinedButton(onClick = { onDeleteWorkflow(workflow.id) }) { Text("DELETE DRAFT") }
                        }
                    }
                }
            }
        }

        }

        if (showObservationHistory) {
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
            Text("No device events recorded yet. Enable observation to collect local network and system signals.", color = Color(0xFF91A3AE))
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


private fun formatLearningTimestamp(timestamp: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(timestamp))
