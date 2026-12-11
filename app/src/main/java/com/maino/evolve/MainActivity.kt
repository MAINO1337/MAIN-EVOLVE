package com.maino.evolve

import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.content.Intent
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomateFloArchive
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
import com.maino.evolve.data.WorkflowExecutionRepository
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.observer.ObservationService
import androidx.core.content.ContextCompat
import com.maino.evolve.ui.EvolveDashboard
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.RishBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var observationEnabled by mutableStateOf(false)
    private var shizukuState by mutableStateOf(ShizukuTerminal().state().name)
    private var terminalOutput by mutableStateOf("No terminal command executed.")
    private var rishOutput by mutableStateOf("Rish is not configured.")
    private var rishReady by mutableStateOf(false)
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        shizukuState = if (grantResult == PackageManager.PERMISSION_GRANTED) ShizukuTerminal().state().name else "PERMISSION_REQUIRED"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observationEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE).getBoolean("observation_enabled", false)
        val database = EvolveDatabase.getInstance(applicationContext)
        val eventRepository = EventRepository(database.eventDao())
        val workflowRepository = WorkflowRepository(database.workflowDao(), database.workflowApprovalDao())
        val workflowExecutionRepository = WorkflowExecutionRepository(database.workflowExecutionDao())
        val workflowApprovalRepository = WorkflowApprovalRepository(database.workflowDao(), database.workflowApprovalDao())
        val genomeRepository = GenomeRepository(database.genomeDao())
        lifecycleScope.launch { eventRepository.pruneExpired() }
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        if (observationEnabled) startObservationService()
        rishReady = RishBridge.isReady(this)
        var pendingExportText by mutableStateOf<String?>(null)
        var pendingExportFilename by mutableStateOf("automation.maino.json")
        var pendingFloExportBytes by mutableStateOf<ByteArray?>(null)
        var pendingFloExportFilename by mutableStateOf("automate_flow.flo")

        setContent {
            val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) lifecycleScope.launch {
                    val (filename, bytes) = withContext(Dispatchers.IO) {
                        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                            ?: "imported-automation"
                        val data = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: byteArrayOf()
                        name to data
                    }
                    when (val result = AutomationImportService.import(filename, bytes)) {
                        is AutomationImportResult.NativeFlow -> {
                            workflowRepository.saveFlow(result.flow)
                            Toast.makeText(this@MainActivity, "Imported: ${result.flow.name}", Toast.LENGTH_LONG).show()
                        }
                        is AutomationImportResult.AutomateFloRecognized -> {
                            val archiveMetadata = mapOf(
                                "rawBase64" to result.originalBase64,
                                "sourceFilename" to result.sourceFilename,
                                "detectionMethod" to result.detectionMethod,
                                "filenameExtensionMismatch" to result.filenameExtensionMismatch.toString(),
                                "payloadByteCount" to result.inspection.payloadByteCount.toString(),
                                "blockCount" to result.header.topLevelObjectCount.toString(),
                                "automateVersion" to result.header.version.toString(),
                                "compatibilityLevel" to result.inspection.versionProfile.compatibilityLevel.name,
                                "graphDecodeStatus" to if (result.inspection.graphDecoded) "DECODED" else "NOT DECODED — ORIGINAL BYTES PRESERVED",
                                "graphCompatibilitySummary" to result.inspection.graphCompatibilitySummary,
                                "versionProfile" to result.inspection.versionProfile.envelopeDescription,
                                "nextStatementId" to result.header.nextStatementId.toString(),
                                "inspectionSummary" to result.inspection.summary,
                                "sha256" to result.inspection.sha256,
                                "byteSize" to result.inspection.byteSize.toString(),
                                "printableTextFragments" to result.inspection.printableTextFragmentCount.toString(),
                                "textPreview" to result.inspection.printableTextPreview.joinToString("\n")
                            )
                            val flow = result.decodedFlow?.let { decoded ->
                                decoded.copy(nodes = decoded.nodes.mapIndexed { index, node ->
                                    if (index == 0) node.copy(config = node.config + archiveMetadata) else node
                                })
                            } ?: AutomationFlow(
                                name = filename.substringBeforeLast('.', filename),
                                nodes = listOf(
                                    AutomationNode(
                                        type = AutomationBlockType.OPAQUE_IMPORTED,
                                        title = "Automate v${result.header.version} · ${result.header.topLevelObjectCount} top-level objects",
                                        config = archiveMetadata
                                    )
                                ),
                                sourceFormat = "LLAMALAB_FLO_OPAQUE",
                                sourceVersion = result.header.version.toString()
                            )
                            workflowRepository.saveFlow(flow)
                            val status = result.message
                            Toast.makeText(this@MainActivity, status, Toast.LENGTH_LONG).show()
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


            val floExportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri ->
                val bytes = pendingFloExportBytes
                if (uri != null && bytes != null) lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(bytes)
                            stream.flush()
                        } ?: error("Unable to open .flo export destination.")
                    }.onSuccess {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Original Automate .flo exported byte-for-byte.", Toast.LENGTH_LONG).show()
                        }
                    }.onFailure {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Automate export failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                pendingFloExportBytes = null
            }

            val events by eventRepository.observeRecentEvents().collectAsState(initial = emptyList())
            val totalEventCount by eventRepository.observeEventCount().collectAsState(initial = 0)
            val workflows by workflowRepository.observeWorkflows().collectAsState(initial = emptyList())
            val approvals by workflowApprovalRepository.observeActiveApprovals().collectAsState(initial = emptyList())
            val executions by workflowExecutionRepository.observeRecent(30).collectAsState(initial = emptyList())
            val genomes by genomeRepository.observeRecent().collectAsState(initial = emptyList())
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF39D5C8),
                secondary = Color(0xFF64B5F6),
                background = Color(0xFF080D12),
                surface = Color(0xFF101820)
            )) {
                EvolveDashboard(
                    events = events,
                    totalEventCount = totalEventCount,
                    workflows = workflows,
                    approvals = approvals,
                    executions = executions,
                    genomes = genomes,
                    onEvolve = { lifecycleScope.launch { genomeRepository.evolveFromDrafts(workflows) } },
                    observationEnabled = observationEnabled,
                    onObservationToggle = { enabled -> updateObservationEnabled(enabled) },
                    onCreateWorkflow = {
                        lifecycleScope.launch { workflowRepository.createStarterWorkflow() }
                    },
                    onSaveOpportunity = { name, steps ->
                        lifecycleScope.launch { workflowRepository.saveDraft(name, steps) }
                    },
                    onSaveAutomationFlow = { flow ->
                        lifecycleScope.launch { workflowRepository.saveFlow(flow) }
                    },
                    onImportAutomationFlow = { importLauncher.launch(arrayOf("*/*")) },
                    onExportAutomationFlow = { flow ->
                        pendingExportText = AutomationFlowCodec.encode(flow)
                        pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".maino.json"
                        exportLauncher.launch(pendingExportFilename)
                    },
                    onExportAutomateFlo = { flow ->
                        runCatching { AutomateFloArchive.restoreOriginalBytes(flow) }
                            .onSuccess { bytes ->
                                pendingFloExportBytes = bytes
                                pendingFloExportFilename = AutomateFloArchive.suggestedFilename(flow)
                                floExportLauncher.launch(pendingFloExportFilename)
                            }
                            .onFailure { error ->
                                Toast.makeText(this@MainActivity, "Original .flo export blocked: ${error.message}", Toast.LENGTH_LONG).show()
                            }
                    },
                    onExportMacroFlow = { flow ->
                        pendingExportText = MacroDroidStyleAdapter.exportMacroJson(flow)
                        pendingExportFilename = flow.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".macro.json"
                        exportLauncher.launch(pendingExportFilename)
                    },
                    onClearHistory = {
                        updateObservationEnabled(false)
                        lifecycleScope.launch { eventRepository.clearAll() }
                    },
                    onDeleteWorkflow = { id ->
                        lifecycleScope.launch { workflowRepository.delete(id) }
                    },
                    onApproveWorkflow = { id ->
                        lifecycleScope.launch {
                            workflowApprovalRepository.approve(id, userConfirmed = true)
                                .onSuccess {
                                    Toast.makeText(this@MainActivity, "Exact workflow scope approved. Execution remains disabled.", Toast.LENGTH_LONG).show()
                                }
                                .onFailure {
                                    Toast.makeText(this@MainActivity, "Approval blocked: ${it.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    },
                    onRevokeWorkflow = { id ->
                        lifecycleScope.launch {
                            val revoked = workflowApprovalRepository.revoke(id)
                            Toast.makeText(
                                this@MainActivity,
                                if (revoked) "Workflow approval revoked." else "No active approval found.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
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
    }

    private fun updateObservationEnabled(enabled: Boolean) {
        observationEnabled = enabled
        getSharedPreferences("evolve_settings", MODE_PRIVATE).edit()
            .putBoolean("observation_enabled", enabled).apply()
        if (enabled) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
            }
            startObservationService()
        } else {
            stopService(Intent(this, ObservationService::class.java))
        }
    }

    private fun startObservationService() {
        val intent = Intent(this, ObservationService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_PERMISSION_REQUEST = 7404
    }
}
