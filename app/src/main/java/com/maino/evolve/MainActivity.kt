package com.maino.evolve

import android.os.Bundle
import android.util.Log
import android.Manifest
import android.os.Build
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.provider.Settings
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
import com.maino.evolve.engine.ApprovedWorkflowDispatcher
import com.maino.evolve.engine.WorkflowAdmissionRequest
import com.maino.evolve.engine.WorkflowExecutionJournal
import com.maino.evolve.engine.WorkflowRunTerminalState
import com.maino.evolve.engine.AutomationFlowRuntime
import com.maino.evolve.engine.AutomationRuntimeActionDispatcher
import com.maino.evolve.engine.RuntimeActionResult
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.GenomeRepository
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.data.WorkflowRunJournal
import com.maino.evolve.data.WorkflowRunRecord
import com.maino.evolve.observer.DeviceObservationService
import com.maino.evolve.observer.UsageActivityObserver
import com.maino.evolve.ui.EvolveDashboard
import com.maino.evolve.compat.AndroidCompatibilityEngine
import com.maino.evolve.compat.runCatchingCancellable
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.RishBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var observationEnabled by mutableStateOf(false)
    private var appActivityObservationEnabled by mutableStateOf(false)
    private var usageAccessGranted by mutableStateOf(false)
    private var shizukuState by mutableStateOf(ShizukuTerminal().state().name)
    private var terminalOutput by mutableStateOf("No terminal command executed.")
    private var rishOutput by mutableStateOf("Rish is not configured.")
    private var rishReady by mutableStateOf(false)
    private var wifiState by mutableStateOf("UNKNOWN")
    private var bluetoothState by mutableStateOf("UNKNOWN")
    private var deviceControlOutput by mutableStateOf("Shizuku device control is not connected.")
    private var screenBrightness by mutableStateOf("UNKNOWN")
    private lateinit var compatibilityEngine: AndroidCompatibilityEngine
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (observationEnabled) {
            if (!granted) Toast.makeText(this, "Notifications are disabled. Observation can still be stopped from the app switch.", Toast.LENGTH_LONG).show()
            startObservationService()
        }
    }
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        shizukuState = if (grantResult == PackageManager.PERMISSION_GRANTED) ShizukuTerminal().state().name else "PERMISSION_REQUIRED"
        Log.i("EvolveShizuku", "SHIZUKU_PERMISSION_RESULT appPid=${android.os.Process.myPid()} appUid=${android.os.Process.myUid()} grantResult=$grantResult state=$shizukuState")
        recordShizukuLifecycleState()
        if (::compatibilityEngine.isInitialized) {
            compatibilityEngine.activateRuntimePatchSession()
            if (shizukuState == "READY") refreshDeviceState()
        }
    }
    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread {
            shizukuState = ShizukuTerminal().state().name
            Log.i("EvolveShizuku", "SHIZUKU_BINDER_RECEIVED appPid=${android.os.Process.myPid()} appUid=${android.os.Process.myUid()} state=$shizukuState")
            recordShizukuLifecycleState()
            compatibilityEngine.activateRuntimePatchSession()
            if (shizukuState == "READY") refreshDeviceState()
        }
    }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread {
            shizukuState = ShizukuTerminal().state().name
            recordShizukuLifecycleState()
            compatibilityEngine.deactivateRuntimePatchSession()
            wifiState = "UNKNOWN"
            bluetoothState = "UNKNOWN"
            deviceControlOutput = "Shizuku binder disconnected. Device controls are unavailable."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        compatibilityEngine = AndroidCompatibilityEngine(this)
        val settingsPreferences = getSharedPreferences("evolve_settings", MODE_PRIVATE)
        observationEnabled = settingsPreferences.getBoolean("observation_enabled", false)
        appActivityObservationEnabled = settingsPreferences.getBoolean("app_activity_observation_enabled", false)
        usageAccessGranted = UsageActivityObserver.hasUsageAccess(this)
        val database = EvolveDatabase.getInstance(applicationContext)
        val eventRepository = EventRepository(database.eventDao())
        val workflowRepository = WorkflowRepository(database.workflowDao())
        val runJournal = WorkflowRunJournal(database.workflowRunDao())
        val runRecovery = CompletableDeferred<Result<Unit>>()
        lifecycleScope.launch(Dispatchers.IO) {
            val recovery = try {
                runJournal.recoverInterrupted()
                runJournal.prune()
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                runRecovery.cancel(cancelled)
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            runRecovery.complete(recovery)
        }
        val approvedDispatcher = ApprovedWorkflowDispatcher(
            runtimeProvider = { flow ->
                AutomationFlowRuntime(
                    actionDispatcher = AutomationRuntimeActionDispatcher { node, _ ->
                        if (node.type == AutomationBlockType.LOG_EVENT) {
                            val message = (node.config["message"] ?: node.title).take(500)
                            eventRepository.record(
                                type = "WORKFLOW_RUNTIME_LOG",
                                source = "AUTOMATION_STUDIO",
                                summary = message,
                                attributes = flow.id
                            )
                            RuntimeActionResult(true, "Local event saved to history.")
                        } else {
                            RuntimeActionResult(
                                false,
                                "No approved local provider handles ${node.type.name}; device and external actions are blocked."
                            )
                        }
                    }
                )
            },
            journal = object : WorkflowExecutionJournal {
                override suspend fun begin(workflowId: String, workflowName: String, trigger: String): String =
                    runJournal.begin(workflowId, workflowName, trigger)

                override suspend fun finish(
                    runId: String,
                    state: WorkflowRunTerminalState,
                    trace: List<String>,
                    blockedReason: String?
                ) {
                    runJournal.finish(
                        id = runId,
                        state = when (state) {
                            WorkflowRunTerminalState.COMPLETED -> WorkflowRunRecord.COMPLETED
                            WorkflowRunTerminalState.BLOCKED -> WorkflowRunRecord.BLOCKED
                            WorkflowRunTerminalState.CANCELLED -> WorkflowRunRecord.CANCELLED
                        },
                        trace = trace,
                        blockedReason = blockedReason
                    )
                }
            }
        )
        val genomeRepository = GenomeRepository(database.genomeDao())
        lifecycleScope.launch { eventRepository.pruneExpired() }
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        shizukuState = ShizukuTerminal().state().name
        compatibilityEngine.activateRuntimePatchSession()
        rishReady = RishBridge.isReady(this)
        var pendingExportText by mutableStateOf<String?>(null)
        var pendingExportFilename by mutableStateOf("automation.maino.json")
        var pendingExportBytes by mutableStateOf<ByteArray?>(null)
        var pendingBinaryFilename by mutableStateOf("automation.flo")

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
                            workflowRepository.saveFlow(result.flow)
                            Toast.makeText(this@MainActivity, "Imported: ${result.flow.name}", Toast.LENGTH_LONG).show()
                        }
                        is AutomationImportResult.AutomateFloRecognized -> {
                            val translationAttempt = runCatching {
                                AutomationImportService.translateRecognizedFlo(filename.removeSuffix(".flo"), result)
                            }
                            val translated = translationAttempt.getOrNull()
                            val flow = translated?.flow ?: AutomationFlow(
                                name = filename.removeSuffix(".flo"),
                                nodes = listOf(
                                    AutomationNode(
                                        type = AutomationBlockType.OPAQUE_IMPORTED,
                                        title = "Automate .flo source attachment",
                                        config = buildMap {
                                            put("rawBase64", result.originalBase64)
                                            put("blockCount", result.header.topLevelObjectCount.toString())
                                            put("automateVersion", result.header.version.toString())
                                            put("nextStatementId", result.header.nextStatementId.toString())
                                            put("decoderStatus", when {
                                                result.complete -> "COMPLETE"
                                                result.unsupportedVersion != null -> "OPAQUE — UNSUPPORTED VERSION"
                                                result.unsupportedTypeId != null -> "PARTIAL — UNKNOWN TYPE"
                                                else -> "PARTIAL — TRAILING DATA"
                                            })
                                            put("decodedBlockCount", result.parsedBlocks.size.toString())
                                            put("parsedBlocksJson", org.json.JSONArray().also { array ->
                                                result.parsedBlocks.forEach { block ->
                                                    array.put(org.json.JSONObject().apply {
                                                        put("statementId", block.statementId)
                                                        put("typeId", block.typeId)
                                                        put("typeName", block.typeName)
                                                        put("cellX", block.cellX)
                                                        put("cellY", block.cellY)
                                                        put("fields", org.json.JSONObject(block.fields))
                                                        put("connections", org.json.JSONObject(block.connections))
                                                    })
                                                }
                                            }.toString())
                                            put("decodedBlocks", result.parsedBlocks.take(40).joinToString("\n") { block ->
                                                val links = block.connections.entries.joinToString { it.key + " → #" + it.value }
                                                val fields = block.fields.filterValues { it.isNotBlank() }
                                                    .entries.joinToString { it.key + "=" + it.value.take(120) }
                                                "#" + block.statementId + " " + block.typeName +
                                                    (if (fields.isBlank()) "" else " | " + fields) +
                                                    (if (links.isBlank()) "" else " | " + links)
                                            })
                                            put("unsupportedTypeId", result.unsupportedTypeId?.toString() ?: "")
                                            put("unsupportedVersion", result.unsupportedVersion?.toString() ?: "")
                                            put("failureOffset", result.failureOffset?.toString() ?: "")
                                            put("trailingBytes", result.trailingBytes.toString())
                                        }
                                    )
                                ),
                                sourceFormat = "LLAMALAB_FLO_OPAQUE",
                                sourceVersion = result.header.version.toString()
                            )
                            workflowRepository.saveFlow(flow)
                            val importMessage = when {
                                translated != null -> "Imported editable .flo graph: ${translated.convertedCount} native, ${translated.opaqueCount} opaque block(s). Original binary preserved." +
                                    if (translated.warnings.isEmpty()) "" else " ${translated.warnings.size} compatibility warning(s) retained."
                                translationAttempt.isFailure -> "Native .flo conversion failed; original attachment preserved. " +
                                    (translationAttempt.exceptionOrNull()?.message ?: "Unknown conversion error.")
                                else -> result.message
                            }
                            Toast.makeText(this@MainActivity, importMessage, Toast.LENGTH_LONG).show()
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

            val originalFloExportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri ->
                val bytes = pendingExportBytes
                if (uri != null && bytes != null) lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(bytes)
                        } ?: error("Unable to open .flo export destination.")
                    }.onSuccess {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Original Automate .flo exported without modification.", Toast.LENGTH_LONG).show()
                        }
                    }.onFailure {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Original .flo export failed: " + it.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
                pendingExportBytes = null
            }

            val events by eventRepository.observeRecentEvents().collectAsState(initial = emptyList())
            val learningEvents by eventRepository.observeLearningEvents().collectAsState(initial = emptyList())
            val totalEventCount by eventRepository.observeEventCount().collectAsState(initial = 0)
            val workflows by workflowRepository.observeWorkflows().collectAsState(initial = emptyList())
            val genomes by genomeRepository.observeRecent().collectAsState(initial = emptyList())
            val runHistory by runJournal.observeRecent().collectAsState(initial = emptyList())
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
                    genomes = genomes,
                    runtimeRunHistory = runHistory,
                    onEvolve = { lifecycleScope.launch { genomeRepository.evolveFromDrafts(workflows) } },
                    observationEnabled = observationEnabled,
                    onObservationToggle = { enabled -> updateObservationEnabled(enabled) },
                    appActivityObservationEnabled = appActivityObservationEnabled,
                    usageAccessGranted = usageAccessGranted,
                    onAppActivityObservationToggle = { enabled -> updateAppActivityObservation(enabled) },
                    onRequestUsageAccess = { requestUsageAccess() },
                    onCreateWorkflow = {
                        lifecycleScope.launch { workflowRepository.createStarterWorkflow() }
                    },
                    onSaveOpportunity = { name, steps, purpose ->
                        lifecycleScope.launch {
                            workflowRepository.saveInferredDraft(name, steps, purpose)
                                .onFailure { Toast.makeText(this@MainActivity, "Draft rejected: ${it.message}", Toast.LENGTH_LONG).show() }
                        }
                    },
                    onUpdateInferredDraft = { id, name, steps, purpose ->
                        lifecycleScope.launch {
                            workflowRepository.updateInferredDraft(id, name, steps, purpose)
                                .onFailure { Toast.makeText(this@MainActivity, "Draft update rejected: ${it.message}", Toast.LENGTH_LONG).show() }
                        }
                    },
                    onTransitionWorkflowStatus = { id, status ->
                        lifecycleScope.launch {
                            workflowRepository.transitionStatus(id, status)
                                .onFailure { Toast.makeText(this@MainActivity, "Workflow status not changed: ${it.message}", Toast.LENGTH_LONG).show() }
                                .onSuccess { Toast.makeText(this@MainActivity, "Workflow status: $status", Toast.LENGTH_SHORT).show() }
                        }
                    },
                    onSaveAutomationFlow = { flow ->
                        lifecycleScope.launch { workflowRepository.saveFlow(flow) }
                    },
                    onRunLocalFlow = { flow, variables, onComplete ->
                        lifecycleScope.launch {
                            val recovery = runRecovery.await()
                            if (recovery.isFailure) {
                                val reason = "Run history recovery failed: ${recovery.exceptionOrNull()?.message ?: "unknown error"}"
                                onComplete(
                                    com.maino.evolve.engine.SafeFlowExecutionResult(
                                        completed = false,
                                        trace = listOf("BLOCKED: $reason"),
                                        variables = variables,
                                        blockedReason = reason
                                    )
                                )
                                return@launch
                            }
                            val storedWorkflow = workflowRepository.getById(flow.id)
                            val request = WorkflowAdmissionRequest(
                                workflowId = flow.id,
                                lifecycleStatus = storedWorkflow?.status ?: "DRAFT",
                                manualInvocation = true,
                                triggerEnabled = false,
                                triggerMatched = false,
                                nowMillis = System.currentTimeMillis(),
                                userApprovalCurrent = true
                            )
                            val dispatch = approvedDispatcher.dispatch(
                                request = request,
                                flow = flow,
                                trigger = "MANUAL",
                                initialVariables = variables
                            )
                            val result = dispatch.execution ?: com.maino.evolve.engine.SafeFlowExecutionResult(
                                completed = false,
                                trace = listOf("BLOCKED: ${dispatch.throttleReason ?: dispatch.admission.reason}"),
                                variables = variables,
                                blockedReason = dispatch.throttleReason ?: dispatch.admission.reason
                            )
                            onComplete(result)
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
                    onExportOriginalFlo = { flow ->
                        val encoded = flow.nodes.firstOrNull { it.type == AutomationBlockType.OPAQUE_IMPORTED }
                            ?.config?.get("rawBase64") ?: flow.sourceExtensions["originalFloBase64"]?.let { raw ->
                                runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
                            }
                        if (!flow.sourceFormat.startsWith("LLAMALAB_FLO") || encoded.isNullOrBlank()) {
                            Toast.makeText(this@MainActivity, "No original Automate .flo attachment is available.", Toast.LENGTH_LONG).show()
                        } else {
                            lifecycleScope.launch(Dispatchers.Default) {
                                val decoded = runCatching { java.util.Base64.getDecoder().decode(encoded) }
                                withContext(Dispatchers.Main) {
                                    decoded.onSuccess { bytes ->
                                        pendingExportBytes = bytes
                                        pendingBinaryFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".flo"
                                        originalFloExportLauncher.launch(pendingBinaryFilename)
                                    }.onFailure {
                                        Toast.makeText(this@MainActivity, "Original .flo attachment is corrupt: " + it.message, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    },
                    onClearHistory = {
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
                                { "EXIT " + it.exitCode + "\n" + it.output },
                                { "ERROR: " + it.message }
                            )
                        }
                    },
                    onRunTerminalCommand = { command ->
                        lifecycleScope.launch {
                            terminalOutput = "Running: " + command
                            val result = ShizukuTerminal().runRaw(this@MainActivity, command)
                            terminalOutput = result.fold(
                                { "EXIT " + it.exitCode + "\n" + it.output },
                                { "ERROR: " + it.message }
                            )
                        }
                    },
                    onRequestShizukuPermission = {
                        runCatching { ShizukuTerminal().requestPermission() }
                            .onFailure { Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show() }
                    },
                    wifiState = wifiState,
                    bluetoothState = bluetoothState,
                    deviceControlOutput = deviceControlOutput,
                    screenBrightness = screenBrightness,
                    onRefreshDeviceState = { refreshShizukuState() },
                    onSetWifiEnabled = { enabled ->
                        lifecycleScope.launch {
                            deviceControlOutput = "Attempting Wi-Fi ${if (enabled) "enable" else "disable"}..."
                            runCatchingCancellable { compatibilityEngine.setWifiEnabled(enabled) }
                                .onSuccess { result ->
                                    wifiState = result.afterState
                                    deviceControlOutput = "${if (result.success) "VERIFIED" else "FAILED"} • Wi-Fi • ${result.method} • ${result.message}"
                                }
                                .onFailure { deviceControlOutput = "WI-FI ERROR: ${it.message}" }
                        }
                    },
                    onSetBluetoothEnabled = { enabled ->
                        lifecycleScope.launch {
                            deviceControlOutput = "Attempting Bluetooth ${if (enabled) "enable" else "disable"}..."
                            runCatchingCancellable { compatibilityEngine.setBluetoothEnabled(enabled) }
                                .onSuccess { result ->
                                    bluetoothState = result.afterState
                                    deviceControlOutput = "${if (result.success) "VERIFIED" else "FAILED"} • Bluetooth • ${result.method} • ${result.message}"
                                }
                                .onFailure { deviceControlOutput = "BLUETOOTH ERROR: ${it.message}" }
                        }
                    },
                    onReadScreenBrightness = {
                        lifecycleScope.launch {
                            val result = runCatchingCancellable {
                                compatibilityEngine.readSetting("system", "screen_brightness")
                            }
                            screenBrightness = result.getOrElse { "ERROR: ${it.message}" }
                            deviceControlOutput = "Read system.screen_brightness through the privileged settings interface."
                        }
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refreshShizukuState()
        rishReady = RishBridge.isReady(this)
        val preferences = getSharedPreferences("evolve_settings", MODE_PRIVATE)
        observationEnabled = preferences.getBoolean("observation_enabled", false)
        appActivityObservationEnabled = preferences.getBoolean("app_activity_observation_enabled", false)
        usageAccessGranted = UsageActivityObserver.hasUsageAccess(this)
        if (observationEnabled) requestNotificationPermissionAndStart()
    }

    private fun recordShizukuLifecycleState() {
        if (!BuildConfig.DEBUG) return
        getSharedPreferences("shizuku_lifecycle_ci", MODE_PRIVATE).edit()
            .putString("app_state", shizukuState)
            .putInt("app_pid", android.os.Process.myPid())
            .putInt("app_uid", android.os.Process.myUid())
            .remove("service_uid")
            .apply()
    }

    private fun refreshShizukuState() {
        if (!::compatibilityEngine.isInitialized) return
        shizukuState = ShizukuTerminal().state().name
        Log.i("EvolveShizuku", "SHIZUKU_STATE appPid=${android.os.Process.myPid()} appUid=${android.os.Process.myUid()} state=$shizukuState")
        recordShizukuLifecycleState()
        if (shizukuState == "READY") {
            compatibilityEngine.activateRuntimePatchSession()
            refreshDeviceState()
        } else {
            compatibilityEngine.deactivateRuntimePatchSession()
            wifiState = "UNKNOWN"
            bluetoothState = "UNKNOWN"
            deviceControlOutput = "Shizuku is unavailable or not authorised. Core dashboard remains available."
        }
    }

    private fun refreshDeviceState() {
        if (!::compatibilityEngine.isInitialized || shizukuState != "READY") return
        lifecycleScope.launch {
            deviceControlOutput = "Reading device capabilities through Shizuku UserService..."
            runCatchingCancellable {
                val info = compatibilityEngine.runtimeInfo()
                Log.i("EvolveShizuku", "USER_SERVICE_BOUND appPid=${android.os.Process.myPid()} appUid=${android.os.Process.myUid()} serviceUid=${info.uid} sdk=${info.sdk}")
                if (BuildConfig.DEBUG) getSharedPreferences("shizuku_lifecycle_ci", MODE_PRIVATE).edit().putInt("service_uid", info.uid).putInt("service_app_pid", android.os.Process.myPid()).apply()
                wifiState = compatibilityEngine.getWifiState()
                bluetoothState = compatibilityEngine.getBluetoothState()
                screenBrightness = compatibilityEngine.readSetting("system", "screen_brightness")
                deviceControlOutput = "UID ${info.uid} • Android ${info.release} (API ${info.sdk}) • ${info.manufacturer} ${info.model} • SELinux ${info.selinuxContext}"
            }.onFailure {
                Log.e("EvolveShizuku", "USER_SERVICE_FAILED appPid=${android.os.Process.myPid()} appUid=${android.os.Process.myUid()} error=${it.message}", it)
                if (BuildConfig.DEBUG) getSharedPreferences("shizuku_lifecycle_ci", MODE_PRIVATE).edit().putInt("service_uid", -1).putInt("service_app_pid", android.os.Process.myPid()).apply()
                deviceControlOutput = "DEVICE CHECK FAILED: ${it.message}"
            }
        }
    }

    private fun updateObservationEnabled(enabled: Boolean) {
        observationEnabled = enabled
        getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
            .putBoolean("observation_enabled", enabled).apply()
        if (enabled) requestNotificationPermissionAndStart()
        else stopService(Intent(this, DeviceObservationService::class.java))
    }

    private fun updateAppActivityObservation(enabled: Boolean) {
        if (enabled && !usageAccessGranted) {
            Toast.makeText(this, "Grant Usage Access in Android Settings first.", Toast.LENGTH_LONG).show()
            requestUsageAccess()
            return
        }
        appActivityObservationEnabled = enabled
        getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
            .putBoolean("app_activity_observation_enabled", enabled).apply()
        if (observationEnabled) startObservationService()
    }

    private fun requestUsageAccess() {
        runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            .onFailure { Toast.makeText(this, "Unable to open Usage Access settings: " + it.message, Toast.LENGTH_LONG).show() }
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
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        if (::compatibilityEngine.isInitialized) {
            compatibilityEngine.deactivateRuntimePatchSession()
            compatibilityEngine.close()
        }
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
