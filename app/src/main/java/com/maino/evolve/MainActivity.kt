package com.maino.evolve

import android.os.Bundle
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.maino.evolve.presentation.EvolveViewModel
import com.maino.evolve.ui.AutomationStudio
import org.koin.androidx.viewmodel.ext.android.viewModel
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
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.RishBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val evolveViewModel: EvolveViewModel by viewModel()
    private var shizukuState by mutableStateOf(ShizukuTerminal().state().name)
    private var terminalOutput by mutableStateOf("No terminal command executed.")
    private var rishOutput by mutableStateOf("Rish is not configured.")
    private var rishReady by mutableStateOf(false)
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (evolveViewModel.uiState.value.observationEnabled) {
            if (!granted) Toast.makeText(this, "Notifications are disabled. Observation can still be stopped from the app switch.", Toast.LENGTH_LONG).show()
            startObservationService()
        }
    }
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        shizukuState = if (grantResult == PackageManager.PERMISSION_GRANTED) ShizukuTerminal().state().name else "PERMISSION_REQUIRED"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        rishReady = RishBridge.isReady(this)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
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
                            evolveViewModel.saveAutomationFlow(result.flow)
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
                            evolveViewModel.saveAutomationFlow(flow)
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

            val uiState by evolveViewModel.uiState.collectAsStateWithLifecycle()
            val navController = rememberNavController()
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF39D5C8),
                secondary = Color(0xFF64B5F6),
                background = Color(0xFF080D12),
                surface = Color(0xFF101820)
            )) {
                NavHost(navController = navController, startDestination = "dashboard") {
                    composable("dashboard") {
                        EvolveDashboard(
                            events = uiState.events,
                            learningEvents = uiState.learningEvents,
                            totalEventCount = uiState.totalEventCount,
                            workflows = uiState.workflows,
                            genomes = uiState.genomes,
                            runtimeRunHistory = uiState.runtimeRunHistory,
                            onEvolve = { evolveViewModel.evolveFromCurrentDrafts() },
                            observationEnabled = uiState.observationEnabled,
                            onObservationToggle = { enabled -> updateObservationEnabled(enabled) },
                            appActivityObservationEnabled = uiState.appActivityObservationEnabled,
                            usageAccessGranted = uiState.usageAccessGranted,
                            onAppActivityObservationToggle = { enabled -> updateAppActivityObservation(enabled) },
                            onRequestUsageAccess = { requestUsageAccess() },
                            onCreateWorkflow = {
                                lifecycleScope.launch { evolveViewModel.createStarterWorkflow() }
                            },
                            onSaveOpportunity = { name, steps, purpose ->
                                lifecycleScope.launch {
                                    evolveViewModel.saveInferredDraft(name, steps, purpose)
                                        .onFailure { Toast.makeText(this@MainActivity, "Draft rejected: ${it.message}", Toast.LENGTH_LONG).show() }
                                }
                            },
                            onUpdateInferredDraft = { id, name, steps, purpose ->
                                lifecycleScope.launch {
                                    evolveViewModel.updateInferredDraft(id, name, steps, purpose)
                                        .onFailure { Toast.makeText(this@MainActivity, "Draft update rejected: ${it.message}", Toast.LENGTH_LONG).show() }
                                }
                            },
                            onTransitionWorkflowStatus = { id, status ->
                                lifecycleScope.launch {
                                    evolveViewModel.transitionWorkflowStatus(id, status)
                                        .onFailure { Toast.makeText(this@MainActivity, "Workflow status not changed: ${it.message}", Toast.LENGTH_LONG).show() }
                                        .onSuccess { Toast.makeText(this@MainActivity, "Workflow status: $status", Toast.LENGTH_SHORT).show() }
                                }
                            },
                            onOpenAutomationStudio = { navController.navigate("automation") },
                            onClearHistory = {
                                updateObservationEnabled(false)
                                lifecycleScope.launch { evolveViewModel.clearHistory() }
                            },
                            onDeleteWorkflow = { id ->
                                lifecycleScope.launch { evolveViewModel.deleteWorkflow(id) }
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
                            }
                        )
                    }
                    composable("automation") {
                        AutomationStudio(
                            workflows = uiState.workflows,
                            onSave = { flow ->
                                lifecycleScope.launch { evolveViewModel.saveAutomationFlow(flow) }
                            },
                            onImport = { importLauncher.launch(arrayOf("*/*")) },
                            onRunLocalFlow = { flow, variables, onComplete ->
                                lifecycleScope.launch {
                                    onComplete(evolveViewModel.runLocalFlow(flow, variables))
                                }
                            },
                            onExport = { flow ->
                                pendingExportText = AutomationFlowCodec.encode(flow)
                                pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".maino.json"
                                exportLauncher.launch(pendingExportFilename)
                            },
                            onExportMacro = { flow ->
                                pendingExportText = MacroDroidStyleAdapter.exportMacroJson(flow)
                                pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".macro.json"
                                exportLauncher.launch(pendingExportFilename)
                            },
                            onExportFlo = { flow ->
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
                            onClose = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        shizukuState = ShizukuTerminal().state().name
        rishReady = RishBridge.isReady(this)
        evolveViewModel.setUsageAccessGranted(UsageActivityObserver.hasUsageAccess(this))
        lifecycleScope.launch {
            if (evolveViewModel.currentSettings().observationEnabled) requestNotificationPermissionAndStart()
        }
    }

    private fun updateObservationEnabled(enabled: Boolean) {
        evolveViewModel.setObservationEnabled(enabled)
        if (enabled) requestNotificationPermissionAndStart()
        else stopService(Intent(this, DeviceObservationService::class.java))
    }

    private fun updateAppActivityObservation(enabled: Boolean) {
        if (enabled && !UsageActivityObserver.hasUsageAccess(this)) {
            Toast.makeText(this, "Grant Usage Access in Android Settings first.", Toast.LENGTH_LONG).show()
            requestUsageAccess()
            return
        }
        evolveViewModel.setAppActivityObservationEnabled(enabled)
        if (evolveViewModel.uiState.value.observationEnabled) startObservationService()
    }

    private fun requestUsageAccess() {
        runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            .onFailure { Toast.makeText(this, "Unable to open Usage Access settings: " + it.message, Toast.LENGTH_LONG).show() }
    }

    private fun requestNotificationPermissionAndStart() {
        lifecycleScope.launch {
            val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (permissionMissing && !evolveViewModel.currentSettings().notificationPermissionPrompted) {
                evolveViewModel.markNotificationPermissionPrompted()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startObservationService()
            }
        }
    }

    private fun startObservationService() {
        val intent = Intent(this, DeviceObservationService::class.java)
            .setAction(DeviceObservationService.ACTION_START)
        runCatching { ContextCompat.startForegroundService(this, intent) }
            .onFailure {
                evolveViewModel.setObservationEnabled(false)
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
