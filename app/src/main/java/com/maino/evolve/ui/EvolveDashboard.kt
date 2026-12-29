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
import androidx.compose.ui.unit.dp
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.ui.theme.EvolvePalette
import com.maino.evolve.ui.theme.EvolveTypeScale
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.engine.SafeFlowExecutionResult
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
    appActivityObservationEnabled: Boolean,
    usageAccessGranted: Boolean,
    onAppActivityObservationToggle: (Boolean) -> Unit,
    onRequestUsageAccess: () -> Unit,
    onCreateWorkflow: () -> Unit,
    onSaveOpportunity: (String, List<String>, String) -> Unit,
    onUpdateInferredDraft: (String, String, List<String>, String) -> Unit,
    onTransitionWorkflowStatus: (String, String) -> Unit,
    onClearHistory: () -> Unit,
    onDeleteWorkflow: (String) -> Unit,
    onOpenAutomationStudio: () -> Unit,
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
                Text("AUTONOMOUS AUTOMATION LAB", fontSize = EvolveTypeScale.caption, color = EvolvePalette.textSubtle)
            }
            Text("● LOCAL", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
        }
        Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceElevated)) {
            Column(Modifier.padding(14.dp)) {
                Text("EVOLUTION TERMINAL", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
                Spacer(Modifier.height(6.dp))
                Text("> Local database connected", color = EvolvePalette.success, fontSize = EvolveTypeScale.body)
                Text("> User-controlled background observation service", color = EvolvePalette.success, fontSize = EvolveTypeScale.body)
                Text("> Local signals only; no screen content or messages", color = EvolvePalette.success, fontSize = EvolveTypeScale.body)
                Text("> Sequence learning: local event history", color = EvolvePalette.success, fontSize = EvolveTypeScale.body)
                Text("> Workflow storage: local Room database", color = EvolvePalette.success, fontSize = EvolveTypeScale.body)
                Text("> Real-world automation: disabled", color = EvolvePalette.warning, fontSize = EvolveTypeScale.body)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("DEVICE OBSERVATION", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
                Text(if (observationEnabled) "Background observation active — persistent notification" else "Observation paused (off by default)", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.small)
            }
            Switch(checked = observationEnabled, onCheckedChange = onObservationToggle)
        }
        Text("Observation starts only when enabled. Android notification permission controls whether the persistent Stop notification appears in the notification drawer.", color = EvolvePalette.textMuted, fontSize = EvolveTypeScale.caption)
        Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surface)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("OPTIONAL APP ACTIVITY CONTEXT", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
                Text(if (usageAccessGranted) "Usage Access: granted" else "Usage Access: not granted",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                Text("Records app package names when apps enter the foreground. It does not read screen text, activity names, notifications, keystrokes or messages. Data stays on this device and is used only while device observation is active.",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (appActivityObservationEnabled) "App context enabled" else "App context disabled",
                        color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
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
        Text("Analysed ${learningReport.analysedEventCount} stored events | Reconstructed sessions: ${learningReport.taskSessions.size}", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.small)
        if (learningReport.recurrencePredictions.isNotEmpty()) {
            Text("RECURRENCE SIGNALS", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
            learningReport.recurrencePredictions.take(3).forEach { prediction ->
                Text("${prediction.eventType}: median interval ${prediction.medianIntervalMillis / 60000L} min | heuristic confidence ${(prediction.confidence * 100).toInt()}%", color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
            }
        }
        if (triggerWindows.isNotEmpty()) {
            Text("ESTIMATED TRIGGER WINDOWS", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
            triggerWindows.take(3).forEach { window ->
                Text(
                    "${window.eventType}: ${formatLearningTimestamp(window.earliestAtMillis)} — ${formatLearningTimestamp(window.latestAtMillis)}",
                    color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small
                )
                Text(
                    "Expected: ${formatLearningTimestamp(window.expectedAtMillis)} | ${window.confidenceBand.name} confidence | ${window.observations} observations",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption
                )
            }
            Text(
                "These are bounded statistical estimates from past intervals, not guaranteed event times. EVOLVE does not schedule or execute actions from these windows.",
                color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption
            )
        }
        if (learningReport.recurringTaskPatterns.isNotEmpty()) {
            Text("REPEATING TASK SHAPES", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
            learningReport.recurringTaskPatterns.take(3).forEach { pattern ->
                Text("${pattern.eventSignature.replace("|", " + ")} | ${pattern.sessionCount} sessions",
                    color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
                Text("Typical interval: ${pattern.medianIntervalMillis / 3_600_000L} h | next estimated: ${formatLearningTimestamp(pattern.nextExpectedTimestamp)}",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                Text("Evidence score: ${(pattern.heuristicEvidenceScore * 100).toInt()}% | purpose not established",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
            }
        }
        if (learningReport.activityHypotheses.isNotEmpty()) {
            Text("OBSERVED ACTIVITY CLASSES", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
            learningReport.activityHypotheses.take(4).forEach { hypothesis ->
                Text("${hypothesis.activityClass} | evidence score ${(hypothesis.heuristicEvidenceScore * 100).toInt()}% | ${hypothesis.supportingEventCount} signals",
                    color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
                Text(hypothesis.explanation + " User purpose: not established.",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
            }
        }
        if (learningReport.taskSessions.isNotEmpty()) {
            Text("LATEST RECONSTRUCTED SESSIONS", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
            learningReport.taskSessions.takeLast(3).reversed().forEach { session ->
                Text("${session.eventTypes.joinToString(" → ")} | ${session.events.size} signals | context: ${session.contextFingerprint.ifBlank { "none" }}", color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.caption)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surface)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("LEARNING EVIDENCE AUDIT", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.small)
                Text("${evidenceSummary.totalSignals} valid signals | ${evidenceSummary.sessionCount} reconstructed sessions",
                    color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
                Text("${evidenceSummary.appForegroundSignals} app foreground signals | ${evidenceSummary.distinctObservedPackages} distinct packages | ${evidenceSummary.appContextCoveragePercent}% of signals",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                Text(
                    if (evidenceSummary.earliestTimestamp != null && evidenceSummary.latestTimestamp != null)
                        "Evidence window: ${formatLearningTimestamp(evidenceSummary.earliestTimestamp)} — ${formatLearningTimestamp(evidenceSummary.latestTimestamp)}"
                    else "Evidence window: no valid observations",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption
                )
                if (evidenceSummary.topObservedPackages.isNotEmpty()) {
                    Text("MOST OBSERVED APPS", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.caption)
                    evidenceSummary.topObservedPackages.forEach { item ->
                        Text("${item.packageName} · ${item.observations} observations",
                            color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.caption)
                    }
                }
                Text("Package names are metadata only. Frequency does not establish task purpose or grant permission to automate an app.",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
            }
        }

        Text("AUTO-DISCOVERED OPPORTUNITIES", style = MaterialTheme.typography.titleMedium)
        if (opportunities.isEmpty()) {
            Text("No repeatable event sequences yet. The local learner needs more observations.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.body)
        } else {
            opportunityReviews.take(3).forEach { review ->
                val opportunity = review.opportunity
                Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceOpportunity)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(opportunity.name, color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.bodyEmphasis)
                        Text(opportunity.rationale, color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
                        Text("Trigger: ${opportunity.trigger} | Confidence: ${review.confidencePercent}% | Observed: ${review.evidenceOccurrences} times",
                            color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                        Text("Evidence tier: ${opportunity.confidenceLevel.name}", color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.caption)
                        Text(opportunity.evidenceSummary, color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                        Text(
                            when (review.status) {
                                OpportunityReviewStatus.READY_FOR_REVIEW -> "READY FOR YOUR REVIEW"
                                OpportunityReviewStatus.NEEDS_MORE_EVIDENCE -> "MORE OBSERVATIONS REQUIRED"
                                OpportunityReviewStatus.BLOCKED -> "BLOCKED BY SAFETY VALIDATION"
                            },
                            color = when (review.status) {
                                OpportunityReviewStatus.READY_FOR_REVIEW -> EvolvePalette.success
                                OpportunityReviewStatus.NEEDS_MORE_EVIDENCE -> EvolvePalette.warning
                                OpportunityReviewStatus.BLOCKED -> EvolvePalette.error
                            },
                            fontSize = EvolveTypeScale.caption
                        )
                        Text(review.explanation, color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                        if (review.safetyFindings.isNotEmpty()) {
                            review.safetyFindings.forEach { finding ->
                                Text("• " + finding, color = EvolvePalette.warning, fontSize = EvolveTypeScale.caption)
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
                            color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.small)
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
                            color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                        OutlinedTextField(
                            value = editedOpportunitySteps,
                            onValueChange = { editedOpportunitySteps = it.take(8192) },
                            label = { Text("Trigger and workflow steps") },
                            minLines = 4,
                            maxLines = 8
                        )
                        editedDraftValidation.findings.forEach { finding ->
                            Text("• $finding", color = EvolvePalette.error, fontSize = EvolveTypeScale.caption)
                        }
                        if (!purposeValid) Text("Purpose is required (1–500 characters) before this proposal can be saved or reviewed.", color = EvolvePalette.warning, fontSize = EvolveTypeScale.caption)
                        if (editedDraftValidation.isValid && purposeValid) {
                            Text("VALIDATED — local draft only; no approval, schedule, or execution.",
                                color = EvolvePalette.success, fontSize = EvolveTypeScale.caption)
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

        OutlinedButton(onClick = onOpenAutomationStudio, modifier = Modifier.fillMaxWidth()) {
            Text("OPEN AUTOMATION STUDIO")
        }

        Text("GENOME EVOLUTION", style = MaterialTheme.typography.titleMedium)
        Text("Only complete, sandbox-safe manual drafts and explicitly approved inferred proposals are eligible. Archived and unreviewed inferred proposals are excluded.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.body)
        Text("Eligible seeds: $evolutionEligibleCount", color = EvolvePalette.success, fontSize = EvolveTypeScale.caption)
        Button(onClick = onEvolve, enabled = evolutionEligibleCount > 0, modifier = Modifier.fillMaxWidth()) {
            Text("EVOLVE ELIGIBLE SAFE POPULATION")
        }
        if (genomes.isEmpty()) {
            Text("No evolved genomes stored yet.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.small)
        } else {
            Text("Latest generation: ${genomes.maxOf { it.generation }} | Population records: ${genomes.size}",
                color = EvolvePalette.success, fontSize = EvolveTypeScale.small)
            genomes.take(3).forEach { genome ->
                Text("GEN ${genome.generation}  FITNESS ${(genome.fitness * 100).toInt()}%  PARENTS ${genome.parentIds}",
                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
            }
        }

        Text("SHIZUKU TERMINAL", style = MaterialTheme.typography.titleMedium)
        Text("Service: $shizukuTerminalState", color = if (shizukuTerminalState == "READY") EvolvePalette.success else EvolvePalette.warning, fontSize = EvolveTypeScale.small)
        if (shizukuTerminalState == "PERMISSION_REQUIRED") {
            OutlinedButton(onClick = onRequestShizukuPermission) { Text("REQUEST SHIZUKU ACCESS") }
        } else if (shizukuTerminalState == "NOT_RUNNING") {
            Text("Start Shizuku first. EVOLVE cannot silently grant ADB/root privileges.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
        }
        Text("Diagnostic commands use Rish through the Shizuku shell. Install both Rish files before running commands.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
        Text("RISH TERMINAL", style = MaterialTheme.typography.titleMedium)
        Text(if (rishReady) "Rish files installed" else "Rish requires two files from Shizuku: rish + rish_shizuku.dex",
            color = if (rishReady) EvolvePalette.success else EvolvePalette.warning, fontSize = EvolveTypeScale.small)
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
        Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceInset)) {
            Text(rishOutput, modifier = Modifier.fillMaxWidth().padding(10.dp), color = EvolvePalette.success, fontSize = EvolveTypeScale.caption)
        }
        var commandMenuExpanded by remember { mutableStateOf(false) }
        var selectedCommand by remember { mutableStateOf(SafeDiagnosticCommand.IDENTITY) }
        var terminalCommand by remember { mutableStateOf("id") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(selectedCommand.description, color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.small)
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
        Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceInset)) {
            Text(terminalOutput, modifier = Modifier.fillMaxWidth().padding(10.dp), color = EvolvePalette.success, fontSize = EvolveTypeScale.caption)
        }

        Text("WORKFLOW LAB", style = MaterialTheme.typography.titleMedium)
        Text("Drafts are stored locally and never executed.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.body)
        Button(onClick = onCreateWorkflow, modifier = Modifier.fillMaxWidth()) {
            Text("GENERATE STARTER WORKFLOW")
        }
        if (workflows.isEmpty()) {
            Text("No saved workflows yet.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.body)
        } else {
            LazyColumn(Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(workflows, key = { it.id }) { workflow ->
                    val steps = workflow.steps.lines()
                    val rejected = steps.map { safetyGate.evaluate(it) }.firstOrNull { !it.allowedInSandbox }
                    Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceCard)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(workflow.name, color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.bodyEmphasis)
                                Text(workflow.status, color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
                            }
                            if (workflow.origin == "INFERRED") {
                                Text("USER-CONFIRMED PURPOSE: " + workflow.userPurpose.ifBlank { "Not provided" }, color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.caption)
                                Text(
                                    "INFERRED PROPOSAL · ${workflow.status} · UPDATED ${formatLearningTimestamp(workflow.updatedAt)}",
                                    color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.micro
                                )
                                if (workflow.reviewedAt != null) {
                                    Text("Reviewed: ${formatLearningTimestamp(workflow.reviewedAt)}", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.micro)
                                }
                                if (workflow.approvedAt != null) {
                                    Text("Approved: ${formatLearningTimestamp(workflow.approvedAt)} — NOT EXECUTABLE", color = EvolvePalette.warning, fontSize = EvolveTypeScale.micro)
                                }
                            }
                            steps.forEach { step ->
                                val decision = safetyGate.evaluate(step)
                                Text(
                                    (if (decision.allowedInSandbox) "[SAFE] " else "[BLOCKED] ") + step,
                                    color = if (decision.allowedInSandbox) EvolvePalette.success else EvolvePalette.warning,
                                    fontSize = EvolveTypeScale.small
                                )
                            }
                            if (rejected != null) Text(rejected.reason, color = EvolvePalette.warning, fontSize = EvolveTypeScale.caption)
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
                                    color = if (result.completed) EvolvePalette.success else EvolvePalette.warning, fontSize = EvolveTypeScale.small)
                                result.trace.forEach { line ->
                                    Text(line, color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.caption)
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
            Text("No local runtime attempts recorded.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.small)
        } else {
            runtimeRunHistory.take(8).forEach { run ->
                Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceCard)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(run.workflowName, color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
                            Text(run.state, color = when (run.state) {
                                WorkflowRunRecord.COMPLETED -> EvolvePalette.success
                                WorkflowRunRecord.RUNNING -> EvolvePalette.info
                                else -> EvolvePalette.warning
                            }, fontSize = EvolveTypeScale.caption)
                        }
                        Text("${run.trigger} · ${formatLearningTimestamp(run.startedAt)}", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.micro)
                        run.blockedReason.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = EvolvePalette.warning, fontSize = EvolveTypeScale.caption)
                        }
                        run.trace.lineSequence().take(3).forEach { line ->
                            Text(line, color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.micro)
                        }
                    }
                }
            }
            Text("Interrupted runs are marked and are never replayed automatically.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.micro)
        }

        Text("DISCOVERED EVENT TYPES", style = MaterialTheme.typography.titleMedium)
        if (patterns.isEmpty()) {
            Text("No event type has repeated three times yet.", color = EvolvePalette.textSecondary, fontSize = EvolveTypeScale.body)
        } else {
            patterns.take(3).forEach { pattern ->
                Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceCard)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(pattern.key, color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
                        Text(pattern.description, color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.bodyEmphasis)
                        Text("Confidence: " + (pattern.confidence * 100).toInt() + "%", color = EvolvePalette.textMuted, fontSize = EvolveTypeScale.caption)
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
            Text("No device events recorded yet. Enable observation to collect local network and system signals.", color = EvolvePalette.textSecondary)
        } else {
            events.take(30).forEach { event ->
                Card(colors = CardDefaults.cardColors(containerColor = EvolvePalette.surfaceCard)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(event.type, color = EvolvePalette.brandPrimary, fontSize = EvolveTypeScale.body)
                        Text(event.summary, color = EvolvePalette.textPrimary, fontSize = EvolveTypeScale.bodyEmphasis)
                        Text(event.source, color = EvolvePalette.textMuted, fontSize = EvolveTypeScale.caption)
                    }
                }
            }
            Text("Showing the latest 30 of up to 100 loaded events.", color = EvolvePalette.textMuted, fontSize = EvolveTypeScale.caption)
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = EvolvePalette.surface)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = EvolvePalette.textMuted, fontSize = EvolveTypeScale.micro)
            Text(value, style = MaterialTheme.typography.headlineMedium)
        }
    }
}


private fun formatLearningTimestamp(timestamp: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(timestamp))
