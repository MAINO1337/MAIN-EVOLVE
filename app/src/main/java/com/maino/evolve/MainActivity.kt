package com.maino.evolve

import android.os.Bundle
import android.Manifest
import android.os.Build
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationImportResult
import com.maino.evolve.automation.AutomationImportService
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.MacroDroidStyleAdapter
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.GenomeRepository
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.data.WorkflowExecutionRecord
import com.maino.evolve.engine.NexFlowTimeTriggerCalculator
import com.maino.evolve.engine.WorkflowScheduler
import com.maino.evolve.engine.WorkflowExecutionSettings
import com.maino.evolve.observer.DeviceObservationService
import com.maino.evolve.ui.EvolveDashboard
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.RishBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var observationEnabled by mutableStateOf(false)
    private var liveExecutionEnabled by mutableStateOf(false)
    private var taskCaptureEnabled by mutableStateOf(false)
    private var shizukuState by mutableStateOf(ShizukuTerminal().state().name)
    private var terminalOutput by mutableStateOf("No terminal command executed.")
    private var rishOutput by mutableStateOf("Rish is not configured.")
    private var rishReady by mutableStateOf(false)
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (observationEnabled) {
            if (!granted) Toast.makeText(this, "Notifications are disabled. Observation can still be stopped from the app switch.", Toast.LENGTH_LONG).show()
            startObservationService()
        }
    }
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        shizukuState = if (grantResult == PackageManager.PERMISSION_GRANTED) ShizukuTerminal().state().name else "PERMISSION_REQUIRED"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observationEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE).getBoolean("observation_enabled", false)
        liveExecutionEnabled = WorkflowExecutionSettings.isEnabled(applicationContext)
        taskCaptureEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE).getBoolean("task_capture_enabled", false)
        val database = EvolveDatabase.getInstance(applicationContext)
        val eventRepository = EventRepository(database.eventDao())
        val workflowRepository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
        val workflowApprovalRepository = WorkflowApprovalRepository(database)
        val workflowExecutionDao = database.workflowExecutionDao()
        val genomeRepository = GenomeRepository(database.genomeDao())
        lifecycleScope.launch { eventRepository.pruneExpired() }
        lifecycleScope.launch(Dispatchers.IO) {
            WorkflowScheduler.syncAllTimeTriggers(applicationContext, workflowApprovalRepository)
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val recoveredAt = System.currentTimeMillis()
            workflowExecutionDao.findRunning().filter { recoveredAt - it.startedAt > 5 * 60 * 1000L }.forEach { interrupted ->
                workflowExecutionDao.insert(interrupted.copy(
                    finishedAt = recoveredAt,
                    trace = interrupted.trace + "\\nINTERRUPTED: App restarted before this run recorded a result.",
                    blockedReason = "Interrupted before completion; app restarted."
                ))
            }
        }
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        rishReady = RishBridge.isReady(this)
        var pendingExportText by mutableStateOf<String?>(null)
        var pendingExportFilename by mutableStateOf("automation.maino.json")

        setContent {
            val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) lifecycleScope.launch {
                    val imported = runCatching {
                        withContext(Dispatchers.IO) {
                            val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                                ?: "imported-automation"
                            name to readBoundedImport(uri)
                        }
                    }
                    if (imported.isFailure) {
                        Toast.makeText(this@MainActivity, "Import failed: ${imported.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val (filename, bytes) = imported.getOrThrow()
                    when (val result = AutomationImportService.import(filename, bytes)) {
                        is AutomationImportResult.NativeFlow -> {
                            val savedFlow = workflowRepository.saveImportedFlow(result.flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, savedFlow.id, workflowApprovalRepository)
                            Toast.makeText(this@MainActivity, "Imported as draft: ${savedFlow.name}", Toast.LENGTH_LONG).show()
                        }
                        is AutomationImportResult.MacroDroidFlows -> {
                            val savedFlows = result.imported.map { workflowRepository.saveImportedFlow(it.flow) }
                            savedFlows.forEach { WorkflowScheduler.syncApprovedSchedules(this@MainActivity, it.id, workflowApprovalRepository) }
                            val warningCount = result.imported.sumOf { it.warnings.size }
                            val rejectedSummary = result.rejected.take(2).joinToString("; ").take(180)
                            Toast.makeText(this@MainActivity,
                                "Imported ${result.imported.size} draft(s); ${warningCount} conversion warning(s); ${result.rejected.size} rejected. " + rejectedSummary,
                                Toast.LENGTH_LONG).show()
                        }
                        is AutomationImportResult.AutomateFloDecoded -> {
                            val savedFlow = workflowRepository.saveImportedFlow(result.flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, savedFlow.id, workflowApprovalRepository)
                            val report = result.compatibility
                            Toast.makeText(
                                this@MainActivity,
                                "Decoded " + (report?.decodedStatementCount ?: result.flow.nodes.size) +
                                    " Automate statements (v" + result.header.version +
                                    "). Review and simulate before use.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        is AutomationImportResult.AutomateFloRecognized -> {
                            val flow = AutomationFlow(
                                name = filename.removeSuffix(".flo"),
                                nodes = listOf(
                                    AutomationNode(
                                        type = AutomationBlockType.OPAQUE_IMPORTED,
                                        title = "Automate .flo source attachment",
                                        config = mapOf(
                                            "rawBase64" to result.originalBase64,
                                            "blockCount" to result.header.topLevelObjectCount.toString(),
                                            "automateVersion" to result.header.version.toString(),
                                            "nextStatementId" to result.header.nextStatementId.toString(),
                                            "unsupportedBlockTypeIds" to result.compatibility?.unsupportedBlockTypeIds.orEmpty().joinToString(","),
                                            "decodedBlockTypeIds" to result.compatibility?.decodedBlockTypeIds.orEmpty().joinToString(","),
                                            "fullyDecoded" to (result.compatibility?.fullyDecoded ?: false).toString(),
                                            "nativeValidationPassed" to (result.compatibility?.nativeValidationPassed ?: false).toString()
                                        )
                                    )
                                ),
                                sourceFormat = "LLAMALAB_FLO_OPAQUE",
                                sourceVersion = result.header.version.toString(),
                                sourcePayloadBase64 = result.originalBase64
                            )
                            val savedFlow = workflowRepository.saveImportedFlow(flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, savedFlow.id, workflowApprovalRepository)
                            val unsupported = result.compatibility?.unsupportedBlockTypeIds.orEmpty()
                            val detail = if (unsupported.isEmpty()) "unsupported layout or version not yet identified" else "unsupported block IDs: " + unsupported.joinToString(", ")
                            Toast.makeText(
                                this@MainActivity,
                                "Automate .flo preserved; not executable. " + detail,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        is AutomationImportResult.Unsupported -> {
                            Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            val rishScriptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) lifecycleScope.launch {
                    RishBridge.installScript(this@MainActivity, uri)
                        .onSuccess {
                            rishReady = RishBridge.isReady(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Rish script installed.", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { Toast.makeText(this@MainActivity, "Rish script install failed: " + it.message, Toast.LENGTH_LONG).show() }
                }
            }
            val rishDexLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) lifecycleScope.launch {
                    RishBridge.installDex(this@MainActivity, uri)
                        .onSuccess {
                            rishReady = RishBridge.isReady(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Rish DEX installed and made read-only.", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { Toast.makeText(this@MainActivity, "Rish DEX install failed: " + it.message, Toast.LENGTH_LONG).show() }
                }
            }
            val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                val content = pendingExportText
                if (uri != null && content != null) lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("Unable to open export destination.")
                    }.onSuccess {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Flow exported.", Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Export failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                pendingExportText = null
            }

            val events by eventRepository.observeRecentEvents().collectAsState(initial = emptyList())
            val learningEvents by eventRepository.observeLearningEvents().collectAsState(initial = emptyList())
            val totalEventCount by eventRepository.observeEventCount().collectAsState(initial = 0)
            val workflows by workflowRepository.observeWorkflows().collectAsState(initial = emptyList())
            val executionHistory by workflowExecutionDao.observeRecent().collectAsState(initial = emptyList())
            val genomes by genomeRepository.observeRecent().collectAsState(initial = emptyList())
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF39D5C8),
                secondary = Color(0xFF64B5F6),
                background = Color(0xFF080D12),
                surface = Color(0xFF101820)
            )) {
                EvolveDashboard(
                    events = events,
                    learningEvents = learningEvents,
                    totalEventCount = totalEventCount,
                    workflows = workflows,
                    executionHistory = executionHistory,
                    genomes = genomes,
                    onEvolve = { lifecycleScope.launch { genomeRepository.evolveFromDrafts(workflows) } },
                    observationEnabled = observationEnabled,
                    liveExecutionEnabled = liveExecutionEnabled,
                    taskCaptureEnabled = taskCaptureEnabled,
                    onTaskCaptureToggle = { enabled -> updateTaskCaptureEnabled(enabled, eventRepository) },
                    onObservationToggle = { enabled ->
                        if (!enabled && taskCaptureEnabled) updateTaskCaptureEnabled(false, eventRepository)
                        updateObservationEnabled(enabled)
                    },
                    onLiveExecutionToggle = { enabled ->
                        liveExecutionEnabled = enabled
                        WorkflowExecutionSettings.setEnabled(applicationContext, enabled)
                        lifecycleScope.launch(Dispatchers.IO) {
                            WorkflowScheduler.syncAllTimeTriggers(applicationContext, workflowApprovalRepository)
                        }
                        Toast.makeText(
                            this@MainActivity,
                            if (enabled) "Live execution enabled. Only explicitly approved workflows can run." else
                                "Live execution disabled. Pending workflow schedules were cancelled.",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    onCreateWorkflow = {
                        lifecycleScope.launch { workflowRepository.createStarterWorkflow() }
                    },
                    onSaveAutomationFlow = { flow ->
                        lifecycleScope.launch {
                            workflowRepository.saveFlow(flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, flow.id, workflowApprovalRepository)
                        }
                    },
                    onApproveAutomationFlow = { flow ->
                        lifecycleScope.launch {
                            val approvalFlow = NexFlowTimeTriggerCalculator.stampOnceTriggers(flow, System.currentTimeMillis())
                            workflowRepository.saveFlow(approvalFlow)
                            val result = withContext(Dispatchers.IO) {
                                workflowApprovalRepository.approve(approvalFlow.id, userConfirmed = true)
                            }
                            if (result.isSuccess) {
                                WorkflowScheduler.syncApprovedSchedules(this@MainActivity, approvalFlow.id, workflowApprovalRepository)
                            }
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    this@MainActivity,
                                    result.fold(
                                        { "Workflow approved for its validated safe subset. Enable LIVE EXECUTION in Automation Studio to run it." },
                                        { "Approval rejected: ${it.message}" }
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    onRevokeWorkflowApproval = { workflowId ->
                        lifecycleScope.launch {
                            val revoked = withContext(Dispatchers.IO) {
                                workflowApprovalRepository.revoke(workflowId)
                            }
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, workflowId, workflowApprovalRepository)
                            Toast.makeText(
                                this@MainActivity,
                                if (revoked) "Workflow approval revoked." else "No active approval was found.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    onRunAutomationFlow = { flow ->
                        lifecycleScope.launch {
                            if (!liveExecutionEnabled) {
                                Toast.makeText(this@MainActivity, "Enable LIVE EXECUTION in Automation Studio first.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            workflowRepository.saveFlow(flow)
                            if (!workflowApprovalRepository.isApprovedAndCurrent(flow.id)) {
                                Toast.makeText(this@MainActivity, "Approve this exact saved workflow before execution.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, flow.id, workflowApprovalRepository)
                            WorkflowScheduler.enqueue(this@MainActivity, flow.id, "MANUAL")
                            Toast.makeText(
                                this@MainActivity,
                                "Approved workflow execution queued. Unsupported actions fail closed.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    onScheduleAutomationFlow = { flow, intervalMinutes ->
                        lifecycleScope.launch {
                            workflowRepository.saveFlow(flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, flow.id, workflowApprovalRepository)
                            if (!workflowApprovalRepository.isApprovedAndCurrent(flow.id)) {
                                Toast.makeText(this@MainActivity, "Approve this exact workflow before scheduling it.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            runCatching {
                                WorkflowScheduler.schedulePeriodic(this@MainActivity, flow.id, intervalMinutes)
                            }.onSuccess {
                                Toast.makeText(this@MainActivity,
                                    "Workflow scheduled every $intervalMinutes minutes.", Toast.LENGTH_LONG).show()
                            }.onFailure {
                                Toast.makeText(this@MainActivity, "Schedule failed: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onScheduleDailyAutomationFlow = { flow, timeOfDay ->
                        lifecycleScope.launch {
                            workflowRepository.saveFlow(flow)
                            WorkflowScheduler.syncApprovedSchedules(this@MainActivity, flow.id, workflowApprovalRepository)
                            if (!workflowApprovalRepository.isApprovedAndCurrent(flow.id)) {
                                Toast.makeText(this@MainActivity, "Approve this exact workflow before scheduling it.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            runCatching {
                                WorkflowScheduler.scheduleDaily(this@MainActivity, flow.id, timeOfDay)
                            }.onSuccess {
                                Toast.makeText(this@MainActivity,
                                    "Workflow scheduled daily at $timeOfDay local time.", Toast.LENGTH_LONG).show()
                            }.onFailure {
                                Toast.makeText(this@MainActivity, "Daily schedule failed: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onImportAutomationFlow = { importLauncher.launch(arrayOf("*/*")) },
                    onExportAutomationFlow = { flow ->
                        pendingExportText = AutomationFlowCodec.encode(flow)
                        pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".maino.json"
                        exportLauncher.launch(pendingExportFilename)
                    },
                    onExportMacroFlow = { flow ->
                        pendingExportText = MacroDroidStyleAdapter.exportMacroJson(flow)
                        pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".macro.json"
                        exportLauncher.launch(pendingExportFilename)
                    },
                    onClearHistory = {
                        if (taskCaptureEnabled) updateTaskCaptureEnabled(false, eventRepository)
                        updateObservationEnabled(false)
                        lifecycleScope.launch { eventRepository.clearAll() }
                    },
                    onDeleteWorkflow = { id ->
                        lifecycleScope.launch { workflowRepository.delete(id) }
                    },
                    shizukuTerminalState = shizukuState,
                    terminalOutput = terminalOutput,
                    rishReady = rishReady,
                    rishOutput = rishOutput,
                    onInstallRishScript = { rishScriptLauncher.launch(arrayOf("*/*")) },
                    onInstallRishDex = { rishDexLauncher.launch(arrayOf("*/*")) },
                    onRunRishCommand = { command ->
                        lifecycleScope.launch {
                            rishOutput = "Running through Rish: " + command
                            val result = RishBridge.run(this@MainActivity, command)
                            rishOutput = result.fold(
                                { "EXIT " + it.exitCode + "\\n" + it.output },
                                { "ERROR: " + it.message }
                            )
                        }
                    },
                    onRunTerminalCommand = { command ->
                        lifecycleScope.launch {
                            terminalOutput = "Running: " + command
                            val result = ShizukuTerminal().runRaw(this@MainActivity, command)
                            terminalOutput = result.fold(
                                { "EXIT ${it.exitCode}\\n${it.output}" },
                                { "ERROR: ${it.message}" }
                            )
                        }
                    },
                    onRequestShizukuPermission = {
                        runCatching { ShizukuTerminal().requestPermission() }
                            .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        shizukuState = ShizukuTerminal().state().name
        rishReady = RishBridge.isReady(this)
        observationEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE)
            .getBoolean("observation_enabled", false)
        taskCaptureEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE)
            .getBoolean("task_capture_enabled", false)
        if (taskCaptureEnabled && !observationEnabled) updateObservationEnabled(true)
        if (observationEnabled) requestNotificationPermissionAndStart()
    }

    private fun updateTaskCaptureEnabled(enabled: Boolean, repository: EventRepository) {
        if (taskCaptureEnabled == enabled) return
        if (enabled && !observationEnabled) updateObservationEnabled(true)
        taskCaptureEnabled = enabled
        getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
            .putBoolean("task_capture_enabled", enabled).apply()
        lifecycleScope.launch {
            repository.record(
                if (enabled) "TASK_CAPTURE_STARTED" else "TASK_CAPTURE_STOPPED",
                "AutomateThis",
                if (enabled) "User started an explicit Automate This task capture."
                else "User ended the explicit Automate This task capture."
            )
        }
    }

    private fun updateObservationEnabled(enabled: Boolean) {
        observationEnabled = enabled
        getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
            .putBoolean("observation_enabled", enabled).apply()
        if (enabled) requestNotificationPermissionAndStart()
        else stopService(Intent(this, DeviceObservationService::class.java))
    }

    private fun requestNotificationPermissionAndStart() {
        val preferences = getSharedPreferences("evolve_settings", MODE_PRIVATE)
        val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (permissionMissing && !preferences.getBoolean("notification_permission_prompted", false)) {
            preferences.edit().putBoolean("notification_permission_prompted", true).apply()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startObservationService()
        }
    }

    private fun startObservationService() {
        val intent = Intent(this, DeviceObservationService::class.java)
            .setAction(DeviceObservationService.ACTION_START)
        runCatching { ContextCompat.startForegroundService(this, intent) }
            .onFailure {
                observationEnabled = false
                getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
                    .putBoolean("observation_enabled", false).apply()
                Toast.makeText(this, "Background observation could not start: ${it.message}", Toast.LENGTH_LONG).show()
            }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun readBoundedImport(uri: Uri): ByteArray {
        val input = contentResolver.openInputStream(uri) ?: error("Unable to open selected file.")
        input.use { source ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 5 * 1024 * 1024) { "Import is limited to 5 MB per file." }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }
}
