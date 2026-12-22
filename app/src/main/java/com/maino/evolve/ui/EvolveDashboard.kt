package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.content.Intent
import android.content.ComponentName
import android.provider.Settings
import android.net.Uri
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.ui.AutomationStudio
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.WorkflowExecutionRecord
import com.maino.evolve.data.GenomeRecord
import com.maino.evolve.engine.PatternDetector
import com.maino.evolve.engine.SandboxSimulator
import com.maino.evolve.engine.SimulationResult
import com.maino.evolve.engine.WorkflowCandidate
import com.maino.evolve.engine.AutomateThisLearningEngine
import com.maino.evolve.engine.AutomateThisLearningReport
import com.maino.evolve.engine.LearningReviewFlowFactory
import com.maino.evolve.engine.LearningEvidenceSummary
import com.maino.evolve.engine.OpportunityReviewEngine
import com.maino.evolve.engine.OpportunityReviewStatus
import com.maino.evolve.engine.TriggerWindowAdvisor
import com.maino.evolve.engine.UiDraftActionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.maino.evolve.engine.WorkflowSafetyGate
import com.maino.evolve.terminal.SafeDiagnosticCommand
import com.maino.evolve.observer.UsageStatsObserver

@Composable
fun EvolveDashboard(
    events: List<DeviceEvent>,
    learningEvents: List<DeviceEvent>,
    totalEventCount: Int,
    workflows: List<WorkflowRecord>,
    executionHistory: List<WorkflowExecutionRecord>,
    genomes: List<GenomeRecord>,
    onEvolve: () -> Unit,
    observationEnabled: Boolean,
    liveExecutionEnabled: Boolean,
    onLiveExecutionToggle: (Boolean) -> Unit,
    taskCaptureEnabled: Boolean,
    onTaskCaptureToggle: (Boolean) -> Unit,
    onObservationToggle: (Boolean) -> Unit,
    onCreateWorkflow: () -> Unit,
    onClearHistory: () -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onSaveAutomationFlow: (AutomationFlow) -> Unit,
    onApproveAutomationFlow: (AutomationFlow) -> Unit,
    onRevokeWorkflowApproval: (String) -> Unit,
    onRunAutomationFlow: (AutomationFlow) -> Unit,
    onScheduleAutomationFlow: (AutomationFlow, Long) -> Unit,
    onScheduleDailyAutomationFlow: (AutomationFlow, String) -> Unit,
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
    onRequestShizukuPermission: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var usageAccessGranted by remember { mutableStateOf(UsageStatsObserver.hasUsageAccess(context)) }
    var accessibilityServiceEnabled by remember { mutableStateOf(isEvolveAccessibilityServiceEnabled(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageAccessGranted = UsageStatsObserver.hasUsageAccess(context)
                accessibilityServiceEnabled = isEvolveAccessibilityServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var showAutomationStudio by remember { mutableStateOf(false) }
    if (showAutomationStudio) {
        AutomationStudio(
            workflows = workflows,
            observationEnabled = observationEnabled,
            liveExecutionEnabled = liveExecutionEnabled,
            onLiveExecutionToggle = onLiveExecutionToggle,
            onRequestShizukuPermission = onRequestShizukuPermission,
            onSave = onSaveAutomationFlow,
            onApprove = onApproveAutomationFlow,
            onRevoke = onRevokeWorkflowApproval,
            onRun = onRunAutomationFlow,
            onSchedule = onScheduleAutomationFlow,
            onScheduleDaily = onScheduleDailyAutomationFlow,
            onImport = onImportAutomationFlow,
            onExport = onExportAutomationFlow,
            onExportMacro = onExportMacroFlow,
            onClose = { showAutomationStudio = false }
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
    val opportunityReviews = remember(opportunities) { OpportunityReviewEngine().reviewAll(opportunities) }
    val evidenceSummary = remember(learningEvents, learningReport) {
        LearningEvidenceSummary.build(learningEvents, learningReport)
    }
    val triggerWindows = remember(learningReport.recurrencePredictions) {
        TriggerWindowAdvisor().estimate(learningReport.recurrencePredictions)
    }
    val safetyGate = remember { WorkflowSafetyGate() }
    val simulator = remember { SandboxSimulator(safetyGate) }
    var simulationResults by remember(workflows) { mutableStateOf(emptyMap<String, SimulationResult>()) }
    var showClearConfirmation by remember { mutableStateOf(false) }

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
                Text("> User-controlled background observation service", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Local signals only; no screen content or messages", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Sequence learning: local event history", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Workflow storage: local Room database", color = Color(0xFF8DE6C5), fontSize = 12.sp)
                Text("> Real-world automation: disabled", color = Color(0xFFE6C27A), fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("DEVICE OBSERVATION", color = Color(0xFF39D5C8), fontSize = 12.sp)
                Text(if (observationEnabled) "Background observation active — persistent notification" else "Observation paused (off by default)", color = Color(0xFF91A3AE), fontSize = 11.sp)
            }
            Switch(checked = observationEnabled, onCheckedChange = onObservationToggle)
        }
        Text("Observation is user-controlled. Optional app-usage learning records package identifiers and foreground timing only; it does not read screen content, keystrokes, notifications or messages.", color = Color(0xFF82949F), fontSize = 10.sp)
        SystemAccessReadinessPanel()
        PrivilegedIntegrationPanel(shizukuTerminalState = shizukuTerminalState, onRequestShizukuPermission = onRequestShizukuPermission)
        if (!usageAccessGranted) {
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    .onFailure { Toast.makeText(context, "Unable to open Usage Access settings: " + it.message, Toast.LENGTH_LONG).show() }
            }, modifier = Modifier.fillMaxWidth()) { Text("ENABLE OPTIONAL APP-USAGE LEARNING") }
            Text("Android requires separate Usage Access approval. Network, battery, power and display observation still work without it.", color = Color(0xFFE6C27A), fontSize = 10.sp)
        } else {
            Text("Usage Access granted: package-level foreground transitions are available to the local learner.", color = Color(0xFF8DE6C5), fontSize = 10.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("OBSERVED EVENTS", totalEventCount.toString(), Modifier.weight(1f))
            MetricCard("PATTERNS", patterns.size.toString(), Modifier.weight(1f))
            MetricCard("WORKFLOWS", workflows.size.toString(), Modifier.weight(1f))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("AUTOMATE THIS — TASK CAPTURE", color = Color(0xFF39D5C8), fontSize = 12.sp)
                Text(if (taskCaptureEnabled) "Capture active. Perform the task, then switch this off to finish." else "Start capture, perform one task normally, then stop to review what EVOLVE observed.", color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
            Switch(checked = taskCaptureEnabled, onCheckedChange = onTaskCaptureToggle)
        }
        Text("Capture uses local signals. UI step capture additionally requires the optional Accessibility service. During capture, only app package, view ID, view class and interaction type are stored; text, content descriptions, passwords, keystrokes and notifications are excluded.", color = Color(0xFF82949F), fontSize = 10.sp)
        if (accessibilityServiceEnabled) {
            Text("Accessibility service enabled. UI interaction metadata is collected only while Automate This capture is active.", color = Color(0xFF8DE6C5), fontSize = 10.sp)
        } else {
            OutlinedButton(
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("ENABLE ACCESSIBILITY FOR UI TASK CAPTURE") }
        }
        Text("AUTOMATE THIS — LEARNING INTELLIGENCE", style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                learningReport.captureActive -> "CAPTURE ACTIVE · " + learningReport.captureEventCount + " signals collected so far"
                learningReport.captureCompleted -> "LATEST CAPTURE COMPLETE · " + learningReport.captureEventCount + " signals analyzed"
                learningReport.captureStartTimestamp != null -> "Latest task capture available for review"
                else -> "No explicit task capture yet; background observations are analyzed."
            },
            color = if (learningReport.captureActive) Color(0xFF8DE6C5) else Color(0xFF91A3AE),
            fontSize = 10.sp
        )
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

        Text("LEARNING EVIDENCE", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101E27))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${evidenceSummary.totalSignals} valid signals · ${evidenceSummary.sessionCount} task sessions · ${evidenceSummary.distinctObservedPackages} observed apps",
                    color = Color(0xFFD7E2E8), fontSize = 11.sp
                )
                Text(
                    "App-context coverage: ${evidenceSummary.appContextCoveragePercent}%",
                    color = Color(0xFF8DE6C5), fontSize = 10.sp
                )
                if (evidenceSummary.topObservedPackages.isEmpty()) {
                    Text("No validated app package metadata is available yet.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                } else {
                    evidenceSummary.topObservedPackages.take(3).forEach { observed ->
                        Text("${observed.packageName} · ${observed.observations} observations",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                    }
                }
            }
        }

        Text("AUTO-DISCOVERED OPPORTUNITIES", style = MaterialTheme.typography.titleMedium)
        if (opportunityReviews.isEmpty()) {
            Text("No repeatable event sequences yet. The local learner needs more observations.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            opportunityReviews.take(3).forEach { review ->
                val opportunity = review.opportunity
                val timingSuggestion = learningReport.triggerTimingSuggestions.firstOrNull {
                    it.eventType == opportunity.trigger
                }
                var reviewedPurpose by remember(opportunity.name) { mutableStateOf("") }
                var preferredTiming by remember(opportunity.name, timingSuggestion?.description) {
                    mutableStateOf(timingSuggestion?.description ?: "When " + opportunity.trigger.lowercase().replace("_", " ") + " occurs")
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(opportunity.name, color = Color(0xFF39D5C8), fontSize = 13.sp)
                        Text(opportunity.rationale, color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text(
                            "REVIEW: ${review.status} · ${review.evidenceOccurrences} occurrences · ${review.confidencePercent}% confidence",
                            color = when (review.status) {
                                OpportunityReviewStatus.READY_FOR_REVIEW -> Color(0xFF8DE6C5)
                                OpportunityReviewStatus.NEEDS_MORE_EVIDENCE -> Color(0xFFE6C27A)
                                OpportunityReviewStatus.BLOCKED -> Color(0xFFFF8A80)
                            },
                            fontSize = 10.sp
                        )
                        Text(review.explanation, color = Color(0xFF91A3AE), fontSize = 10.sp)
                        val triggerWindow = triggerWindows.firstOrNull { it.eventType == opportunity.trigger }
                        if (triggerWindow != null) {
                            val windowStart = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(triggerWindow.earliestAtMillis))
                            val windowEnd = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(triggerWindow.latestAtMillis))
                            Text(
                                "Estimated trigger window: $windowStart–$windowEnd · ${triggerWindow.confidenceBand}",
                                color = Color(0xFF8DE6C5), fontSize = 10.sp
                            )
                        }
                        if (review.safetyFindings.isNotEmpty()) {
                            Text(review.safetyFindings.joinToString(" · "), color = Color(0xFFE6C27A), fontSize = 10.sp)
                        }
                        if (opportunity.uiActions.isNotEmpty()) {
                            Text("CAPTURED UI SEQUENCE", color = Color(0xFF39D5C8), fontSize = 10.sp)
                            opportunity.uiActions.forEachIndexed { index, action ->
                                val actionLabel = when (action.type) {
                                    UiDraftActionType.TAP -> "Tap"
                                    UiDraftActionType.SCROLL -> "Scroll ${action.direction}"
                                }
                                Text("${index + 1}. $actionLabel · ${action.resourceId}",
                                    color = Color(0xFFD7E2E8), fontSize = 10.sp)
                            }
                            if (opportunity.textEntryStepCount > 0) {
                                Text(
                                    "Text-entry focus observed ${opportunity.textEntryStepCount} time(s). Typed values were deliberately not captured; add UI_SET_TEXT steps manually.",
                                    color = Color(0xFFE6C27A), fontSize = 10.sp
                                )
                            }
                            Text("Review every selector and approve the workflow separately. Captured steps are not executed automatically.",
                                color = Color(0xFF91A3AE), fontSize = 10.sp)
                        }
                        Text("Observed trigger: ${opportunity.trigger} | Heuristic confidence: ${(opportunity.confidence * 100).toInt()}%",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        if (timingSuggestion != null) {
                            Text(
                                "Timing evidence: ${timingSuggestion.description} · ${timingSuggestion.observations} observations · ${(timingSuggestion.confidence * 100).toInt()}% consistency",
                                color = Color(0xFF8DE6C5), fontSize = 10.sp
                            )
                        }
                        Text("The learner has detected a repeatable pattern, not your intention. Confirm what the task means before saving it.",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        OutlinedTextField(
                            value = reviewedPurpose,
                            onValueChange = { reviewedPurpose = it.take(80) },
                            label = { Text("What were you trying to accomplish?") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = preferredTiming,
                            onValueChange = { preferredTiming = it.take(120) },
                            label = { Text("When should this task normally trigger?") },
                            supportingText = { Text("Saved as your timing preference; this draft does not schedule or execute anything.") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            enabled = reviewedPurpose.isNotBlank() && review.status == OpportunityReviewStatus.READY_FOR_REVIEW,
                            onClick = {
                                val reviewedFlow = LearningReviewFlowFactory.create(
                                    opportunity = opportunity,
                                    purpose = reviewedPurpose,
                                    preferredTiming = preferredTiming
                                )
                                onSaveAutomationFlow(reviewedFlow)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("CONFIRM AND SAVE LEARNING DRAFT") }
                    }
                }
            }
        }

        OutlinedButton(onClick = { showAutomationStudio = true }, modifier = Modifier.fillMaxWidth()) {
            Text("OPEN AUTOMATION STUDIO")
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
        Text("Drafts are stored locally and never executed.", color = Color(0xFF91A3AE), fontSize = 12.sp)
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

        Text("WORKFLOW EXECUTION HISTORY", style = MaterialTheme.typography.titleMedium)
        if (executionHistory.isEmpty()) {
            Text("No workflow execution attempts recorded yet.", color = Color(0xFF91A3AE), fontSize = 11.sp)
        } else {
            executionHistory.take(10).forEach { execution ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text(execution.workflowName, color = Color(0xFF39D5C8), fontSize = 12.sp)
                        val executionStatus = when {
                            execution.blockedReason == "RUNNING" -> "RUNNING"
                            execution.blockedReason == "THROTTLED" -> "THROTTLED"
                            execution.completed -> "COMPLETED"
                            else -> "BLOCKED"
                        }
                        Text(executionStatus + " · " + execution.trigger,
                            color = if (execution.completed) Color(0xFF8DE6C5) else Color(0xFFE6C27A), fontSize = 10.sp)
                        Text(formatLearningTimestamp(execution.startedAt) + " · " +
                            ((execution.finishedAt - execution.startedAt).coerceAtLeast(0L)) + " ms",
                            color = Color(0xFF82949F), fontSize = 9.sp)
                        if (execution.blockedReason.isNotBlank()) {
                            Text(execution.blockedReason, color = Color(0xFFE6C27A), fontSize = 10.sp)
                        }
                        Text(execution.trace.lines().takeLast(3).joinToString("\n"),
                            color = Color(0xFF91A3AE), fontSize = 9.sp)
                    }
                }
            }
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


private fun isEvolveAccessibilityServiceEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    val component = ComponentName(
        context,
        com.maino.evolve.accessibility.EvolveAccessibilityService::class.java
    ).flattenToString()
    return enabled.split(':').any { it.equals(component, ignoreCase = true) }
}
