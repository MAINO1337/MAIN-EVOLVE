package com.maino.evolve.ui

import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.engine.SafeFlowExecutionResult
import com.maino.evolve.ui.AutomationStudio
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.GenomeRecord
import com.maino.evolve.data.WorkflowRunRecord
import com.maino.evolve.engine.PatternDetector
import com.maino.evolve.engine.SandboxSimulator
import com.maino.evolve.engine.SimulationResult
import com.maino.evolve.engine.WorkflowCandidate
import com.maino.evolve.engine.AutomateThisLearningEngine
import com.maino.evolve.engine.AutomateThisLearningReport
import com.maino.evolve.engine.LearningEvidenceSummary
import com.maino.evolve.engine.TriggerWindowAdvisor
import com.maino.evolve.engine.OpportunityReviewEngine
import com.maino.evolve.engine.OpportunityReviewStatus
import com.maino.evolve.engine.OpportunityDraftValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.maino.evolve.engine.WorkflowSafetyGate
import com.maino.evolve.terminal.SafeDiagnosticCommand

@Composable
fun EvolveDashboard(
    events: List<DeviceEvent>,
    learningEvents: List<DeviceEvent>,
    totalEventCount: Int,
    workflows: List<WorkflowRecord>,
    genomes: List<GenomeRecord>,
    runtimeRunHistory: List<WorkflowRunRecord> = emptyList(),
    onEvolve: () -> Unit,
    observationEnabled: Boolean,
    onObservationToggle: (Boolean) -> Unit,
    wifiPersistenceEnabled: Boolean,
    onWifiPersistenceToggle: (Boolean) -> Unit,
    appActivityObservationEnabled: Boolean,
    usageAccessGranted: Boolean,
    onAppActivityObservationToggle: (Boolean) -> Unit,
    onRequestUsageAccess: () -> Unit,
    portalAssistEnabled: Boolean,
    onConfigurePortalAssist: () -> Unit,
    onCreateWorkflow: () -> Unit,
    onSaveOpportunity: (String, List<String>, String) -> Unit,
    onUpdateInferredDraft: (String, String, List<String>, String) -> Unit,
    onTransitionWorkflowStatus: (String, String) -> Unit,
    onClearHistory: () -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onSaveAutomationFlow: (AutomationFlow) -> Unit,
    onRunLocalFlow: (AutomationFlow, Map<String, String>, (SafeFlowExecutionResult) -> Unit) -> Unit,
    onImportAutomationFlow: () -> Unit,
    onExportAutomationFlow: (AutomationFlow) -> Unit,
    onExportMacroFlow: (AutomationFlow) -> Unit,
    onExportOriginalFlo: (AutomationFlow) -> Unit,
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
            onRunLocalFlow = onRunLocalFlow,
            onExport = onExportAutomationFlow,
            onExportMacro = onExportMacroFlow,
            onExportFlo = onExportOriginalFlo,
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
    val evidenceSummary = remember(learningEvents, learningReport) { LearningEvidenceSummary.build(learningEvents, learningReport) }
    val triggerWindows = remember(learningReport.recurrencePredictions) {
        TriggerWindowAdvisor().estimate(learningReport.recurrencePredictions)
    }
    val safetyGate = remember { WorkflowSafetyGate() }
    val simulator = remember { SandboxSimulator(safetyGate) }
    val evolutionEligibleCount = workflows.count { workflow ->
        val lifecycleEligible = when (workflow.origin) {
            "INFERRED" -> workflow.status == "APPROVED"
            "MANUAL", "IMPORTED" -> workflow.status == "DRAFT"
            else -> false
        }
        lifecycleEligible && !workflow.steps.trimStart().startsWith("{")
    }
    var simulationResults by remember(workflows) { mutableStateOf(emptyMap<String, SimulationResult>()) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var editingOpportunity by remember { mutableStateOf(false) }
    var editingWorkflowId by remember { mutableStateOf<String?>(null) }
    var pendingApprovalWorkflowId by remember { mutableStateOf<String?>(null) }
    var editedOpportunityName by remember { mutableStateOf("") }
    var editedOpportunitySteps by remember { mutableStateOf("") }
    var editedOpportunityPurpose by remember { mutableStateOf("") }
    val purposeValid = editedOpportunityPurpose.trim().isNotEmpty() && editedOpportunityPurpose.trim().length <= 500
    val editedDraftValidation = remember(editedOpportunityName, editedOpportunitySteps) {
        OpportunityDraftValidator().validate(editedOpportunityName, editedOpportunitySteps)
    }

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
        Text("Observation starts only when enabled. Android notification permission controls whether the persistent Stop notification appears in the notification drawer.", color = Color(0xFF82949F), fontSize = 10.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("WEAK-SIGNAL WI-FI PERSISTENCE", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("Opt-in foreground monitoring for saved-network reconnects and network-bound health checks. Android retains control of association and roaming; no privileged shell commands or global settings are used.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (wifiPersistenceEnabled) "Wi-Fi recovery monitor enabled" else "Wi-Fi recovery monitor disabled", color = Color(0xFFD7E2E8), fontSize = 11.sp)
                    Switch(checked = wifiPersistenceEnabled, onCheckedChange = onWifiPersistenceToggle)
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CAPTIVE-PORTAL ASSISTANCE", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text(if (portalAssistEnabled) "Accessibility assistance enabled by Android settings." else "Accessibility assistance is not enabled.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                Text("The service watches supported sign-in screens. Allow notifications for one-step approvals. It never reads editable form values, ticks terms boxes, enters credentials or submits forms automatically. Each navigation button requires your explicit approval. With Wi-Fi persistence enabled, each approved action triggers an immediate Wi-Fi-bound 204 probe; a validated session closes the approved portal page.", color = Color(0xFF91A3AE), fontSize = 10.sp)
                OutlinedButton(onClick = onConfigurePortalAssist, modifier = Modifier.fillMaxWidth()) {
                    Text(if (portalAssistEnabled) "REVIEW ACCESSIBILITY SETTINGS" else "ENABLE PORTAL ASSISTANCE")
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("OPTIONAL APP ACTIVITY CONTEXT", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text(if (usageAccessGranted) "Usage Access: granted" else "Usage Access: not granted",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
                Text("Records app package names when apps enter the foreground. It does not read screen text, activity names, notifications, keystrokes or messages. Data stays on this device and is used only while device observation is active.",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (appActivityObservationEnabled) "App context enabled" else "App context disabled",
                        color = Color(0xFFD7E2E8), fontSize = 11.sp)
                    Switch(
                        checked = appActivityObservationEnabled,
                        onCheckedChange = onAppActivityObservationToggle,
                        enabled = usageAccessGranted || appActivityObservationEnabled
                    )
                }
                Button(onClick = onRequestUsageAccess, enabled = !usageAccessGranted) {
                    Text(if (usageAccessGranted) "USAGE ACCESS GRANTED" else "GRANT USAGE ACCESS")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard("OBSERVED EVENTS", totalEventCount.toString(), Modifier.weight(1f))
            MetricCard("PATTERNS", patterns.size.toString(), Modifier.weight(1f))
            MetricCard("WORKFLOWS", workflows.size.toString(), Modifier.weight(1f))
        }

        Text("AUTOMATE THIS — LEARNING INTELLIGENCE", style = MaterialTheme.typography.titleMedium)
        Text("Analysed ${learningReport.analysedEventCount} stored events | Reconstructed sessions: ${learningReport.taskSessions.size}", color = Color(0xFF91A3AE), fontSize = 11.sp)
        if (learningReport.recurrencePredictions.isNotEmpty()) {
            Text("RECURRENCE SIGNALS", color = Color(0xFF39D5C8), fontSize = 11.sp)
            learningReport.recurrencePredictions.take(3).forEach { prediction ->
                Text("${prediction.eventType}: median interval ${prediction.medianIntervalMillis / 60000L} min | heuristic confidence ${(prediction.confidence * 100).toInt()}%", color = Color(0xFFD7E2E8), fontSize = 11.sp)
            }
        }
        if (triggerWindows.isNotEmpty()) {
            Text("ESTIMATED TRIGGER WINDOWS", color = Color(0xFF39D5C8), fontSize = 11.sp)
            triggerWindows.take(3).forEach { window ->
                Text(
                    "${window.eventType}: ${formatLearningTimestamp(window.earliestAtMillis)} — ${formatLearningTimestamp(window.latestAtMillis)}",
                    color = Color(0xFFD7E2E8), fontSize = 11.sp
                )
                Text(
                    "Expected: ${formatLearningTimestamp(window.expectedAtMillis)} | ${window.confidenceBand.name} confidence | ${window.observations} observations",
                    color = Color(0xFF91A3AE), fontSize = 10.sp
                )
            }
            Text(
                "These are bounded statistical estimates from past intervals, not guaranteed event times. EVOLVE does not schedule or execute actions from these windows.",
                color = Color(0xFF91A3AE), fontSize = 10.sp
            )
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

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101820))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("LEARNING EVIDENCE AUDIT", color = Color(0xFF39D5C8), fontSize = 11.sp)
                Text("${evidenceSummary.totalSignals} valid signals | ${evidenceSummary.sessionCount} reconstructed sessions",
                    color = Color(0xFFD7E2E8), fontSize = 11.sp)
                Text("${evidenceSummary.appForegroundSignals} app foreground signals | ${evidenceSummary.distinctObservedPackages} distinct packages | ${evidenceSummary.appContextCoveragePercent}% of signals",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
                Text(
                    if (evidenceSummary.earliestTimestamp != null && evidenceSummary.latestTimestamp != null)
                        "Evidence window: ${formatLearningTimestamp(evidenceSummary.earliestTimestamp)} — ${formatLearningTimestamp(evidenceSummary.latestTimestamp)}"
                    else "Evidence window: no valid observations",
                    color = Color(0xFF91A3AE), fontSize = 10.sp
                )
                if (evidenceSummary.topObservedPackages.isNotEmpty()) {
                    Text("MOST OBSERVED APPS", color = Color(0xFF39D5C8), fontSize = 10.sp)
                    evidenceSummary.topObservedPackages.forEach { item ->
                        Text("${item.packageName} · ${item.observations} observations",
                            color = Color(0xFFD7E2E8), fontSize = 10.sp)
                    }
                }
                Text("Package names are metadata only. Frequency does not establish task purpose or grant permission to automate an app.",
                    color = Color(0xFF91A3AE), fontSize = 10.sp)
            }
        }

        Text("AUTO-DISCOVERED OPPORTUNITIES", style = MaterialTheme.typography.titleMedium)
        if (opportunities.isEmpty()) {
            Text("No repeatable event sequences yet. The local learner needs more observations.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        } else {
            opportunityReviews.take(3).forEach { review ->
                val opportunity = review.opportunity
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10212A))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(opportunity.name, color = Color(0xFF39D5C8), fontSize = 13.sp)
                        Text(opportunity.rationale, color = Color(0xFFD7E2E8), fontSize = 11.sp)
                        Text("Trigger: ${opportunity.trigger} | Confidence: ${review.confidencePercent}% | Observed: ${review.evidenceOccurrences} times",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text("Evidence tier: ${opportunity.confidenceLevel.name}", color = Color(0xFF39D5C8), fontSize = 10.sp)
                        Text(opportunity.evidenceSummary, color = Color(0xFF91A3AE), fontSize = 10.sp)
                        Text(
                            when (review.status) {
                                OpportunityReviewStatus.READY_FOR_REVIEW -> "READY FOR YOUR REVIEW"
                                OpportunityReviewStatus.NEEDS_MORE_EVIDENCE -> "MORE OBSERVATIONS REQUIRED"
                                OpportunityReviewStatus.BLOCKED -> "BLOCKED BY SAFETY VALIDATION"
                            },
                            color = when (review.status) {
                                OpportunityReviewStatus.READY_FOR_REVIEW -> Color(0xFF8DE6C5)
                                OpportunityReviewStatus.NEEDS_MORE_EVIDENCE -> Color(0xFFE6C27A)
                                OpportunityReviewStatus.BLOCKED -> Color(0xFFFF8A80)
                            },
                            fontSize = 10.sp
                        )
                        Text(review.explanation, color = Color(0xFF91A3AE), fontSize = 10.sp)
                        if (review.safetyFindings.isNotEmpty()) {
                            review.safetyFindings.forEach { finding ->
                                Text("• " + finding, color = Color(0xFFE6C27A), fontSize = 10.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                editingWorkflowId = null
                                editedOpportunityName = opportunity.name
                                editedOpportunitySteps = opportunity.steps.joinToString("\n")
                                editedOpportunityPurpose = ""
                                editingOpportunity = true
                            },
                            enabled = review.status == OpportunityReviewStatus.READY_FOR_REVIEW
                        ) {
                            Text(if (review.status == OpportunityReviewStatus.READY_FOR_REVIEW) "REVIEW / EDIT DRAFT" else "NOT READY TO SAVE")
                        }
                    }
                }
            }
        }

        if (editingOpportunity) {
            AlertDialog(
                onDismissRequest = { editingOpportunity = false },
                title = { Text(if (editingWorkflowId == null) "Review inferred automation" else "Edit saved proposal") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Edit the proposal before it is stored. Only allow-listed sandbox steps are accepted; saving never runs the workflow.",
                            color = Color(0xFF91A3AE), fontSize = 11.sp)
                        OutlinedTextField(
                            value = editedOpportunityName,
                            onValueChange = { editedOpportunityName = it.take(100) },
                            label = { Text("Draft name") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = editedOpportunityPurpose,
                            onValueChange = { editedOpportunityPurpose = it.take(500) },
                            label = { Text("What is the real purpose of this task?") },
                            minLines = 2,
                            maxLines = 4
                        )
                        Text("Describe what you are trying to achieve, not just the device signals. This explanation is stored with the draft and never authorizes execution.",
                            color = Color(0xFF91A3AE), fontSize = 10.sp)
                        OutlinedTextField(
                            value = editedOpportunitySteps,
                            onValueChange = { editedOpportunitySteps = it.take(8192) },
                            label = { Text("Trigger and workflow steps") },
                            minLines = 4,
                            maxLines = 8
                        )
                        editedDraftValidation.findings.forEach { finding ->
                            Text("• $finding", color = Color(0xFFFF8A80), fontSize = 10.sp)
                        }
                        if (!purposeValid) Text("Purpose is required (1–500 characters) before this proposal can be saved or reviewed.", color = Color(0xFFE6C27A), fontSize = 10.sp)
                        if (editedDraftValidation.isValid && purposeValid) {
                            Text("VALIDATED — local draft only; no approval, schedule, or execution.",
                                color = Color(0xFF8DE6C5), fontSize = 10.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = editedDraftValidation.isValid && purposeValid,
                        onClick = {
                            val existingId = editingWorkflowId
                            if (existingId == null) {
                                onSaveOpportunity(editedOpportunityName.trim(), editedDraftValidation.normalizedSteps, editedOpportunityPurpose.trim())
                            } else {
                                onUpdateInferredDraft(existingId, editedOpportunityName.trim(), editedDraftValidation.normalizedSteps, editedOpportunityPurpose.trim())
                            }
                            editingOpportunity = false
                            editingWorkflowId = null
                        }
                    ) { Text("SAVE DRAFT") }
                },
                dismissButton = {
                    TextButton(onClick = { editingOpportunity = false; editingWorkflowId = null }) { Text("CANCEL") }
                }
            )
        }

        if (pendingApprovalWorkflowId != null) {
            AlertDialog(
                onDismissRequest = { pendingApprovalWorkflowId = null },
                title = { Text("Approve this workflow proposal?") },
                text = { Text("Approval records your explicit review decision only. MAINO EVOLVE does not execute, schedule, or grant device permissions to this workflow.") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingApprovalWorkflowId?.let { onTransitionWorkflowStatus(it, "APPROVED") }
                        pendingApprovalWorkflowId = null
                    }) { Text("APPROVE — KEEP INACTIVE") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingApprovalWorkflowId = null }) { Text("CANCEL") }
                }
            )
        }

        OutlinedButton(onClick = { showAutomationStudio = true }, modifier = Modifier.fillMaxWidth()) {
            Text("OPEN AUTOMATION STUDIO")
        }

        Text("GENOME EVOLUTION", style = MaterialTheme.typography.titleMedium)
        Text("Only complete, sandbox-safe manual drafts and explicitly approved inferred proposals are eligible. Archived and unreviewed inferred proposals are excluded.", color = Color(0xFF91A3AE), fontSize = 12.sp)
        Text("Eligible seeds: $evolutionEligibleCount", color = Color(0xFF8DE6C5), fontSize = 10.sp)
        Button(onClick = onEvolve, enabled = evolutionEligibleCount > 0, modifier = Modifier.fillMaxWidth()) {
            Text("EVOLVE ELIGIBLE SAFE POPULATION")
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
                            if (workflow.origin == "INFERRED") {
                                Text("USER-CONFIRMED PURPOSE: " + workflow.userPurpose.ifBlank { "Not provided" }, color = Color(0xFFD7E2E8), fontSize = 10.sp)
                                Text(
                                    "INFERRED PROPOSAL · ${workflow.status} · UPDATED ${formatLearningTimestamp(workflow.updatedAt)}",
                                    color = Color(0xFF91A3AE), fontSize = 9.sp
                                )
                                if (workflow.reviewedAt != null) {
                                    Text("Reviewed: ${formatLearningTimestamp(workflow.reviewedAt)}", color = Color(0xFF91A3AE), fontSize = 9.sp)
                                }
                                if (workflow.approvedAt != null) {
                                    Text("Approved: ${formatLearningTimestamp(workflow.approvedAt)} — NOT EXECUTABLE", color = Color(0xFFE6C27A), fontSize = 9.sp)
                                }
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
                            if (workflow.origin == "INFERRED" && workflow.status != "ARCHIVED" && workflow.status != "APPROVED") {
                                OutlinedButton(onClick = {
                                    editingWorkflowId = workflow.id
                                    editedOpportunityName = workflow.name
                                    editedOpportunitySteps = workflow.steps
                                    editedOpportunityPurpose = workflow.userPurpose
                                    editingOpportunity = true
                                }) { Text("EDIT PROPOSAL") }
                            }
                            if (workflow.origin == "INFERRED") {
                                when (workflow.status) {
                                    "DRAFT" -> OutlinedButton(
                                        onClick = { onTransitionWorkflowStatus(workflow.id, "REVIEWED") },
                                        enabled = workflow.userPurpose.isNotBlank()
                                    ) {
                                        Text(if (workflow.userPurpose.isNotBlank()) "MARK REVIEWED" else "ADD PURPOSE BEFORE REVIEW")
                                    }
                                    "REVIEWED" -> OutlinedButton(onClick = { pendingApprovalWorkflowId = workflow.id }) {
                                        Text("APPROVE — KEEP INACTIVE")
                                    }
                                }
                                if (workflow.status != "ARCHIVED") {
                                    TextButton(onClick = { onTransitionWorkflowStatus(workflow.id, "ARCHIVED") }) { Text("ARCHIVE") }
                                }
                            }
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

        Text("LOCAL EXECUTION JOURNAL", style = MaterialTheme.typography.titleMedium)
        if (runtimeRunHistory.isEmpty()) {
            Text("No local runtime attempts recorded.", color = Color(0xFF91A3AE), fontSize = 11.sp)
        } else {
            runtimeRunHistory.take(8).forEach { run ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111B23))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(run.workflowName, color = Color(0xFF39D5C8), fontSize = 12.sp)
                            Text(run.state, color = when (run.state) {
                                WorkflowRunRecord.COMPLETED -> Color(0xFF8DE6C5)
                                WorkflowRunRecord.RUNNING -> Color(0xFF64B5F6)
                                else -> Color(0xFFE6C27A)
                            }, fontSize = 10.sp)
                        }
                        Text("${run.trigger} · ${formatLearningTimestamp(run.startedAt)}", color = Color(0xFF91A3AE), fontSize = 9.sp)
                        run.blockedReason.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = Color(0xFFE6C27A), fontSize = 10.sp)
                        }
                        run.trace.lineSequence().take(3).forEach { line ->
                            Text(line, color = Color(0xFF91A3AE), fontSize = 9.sp)
                        }
                    }
                }
            }
            Text("Interrupted runs are marked and are never replayed automatically.", color = Color(0xFF91A3AE), fontSize = 9.sp)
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
