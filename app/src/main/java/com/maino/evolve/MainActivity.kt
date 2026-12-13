package com.maino.evolve

import android.os.Bundle
import android.Manifest
import android.os.Build
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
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
import com.maino.evolve.data.AutonomousActionRepository
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.observer.DeviceObservationService
import com.maino.evolve.observer.AppUsageObserver
import com.maino.evolve.ui.EvolveDashboard
import com.maino.evolve.optimizer.AndroidDeviceHealthReader
import com.maino.evolve.optimizer.DeviceHealthSnapshot
import com.maino.evolve.optimizer.OptimizationPreference
import com.maino.evolve.optimizer.OptimizerPreferences
import com.maino.evolve.optimizer.OptimizationId
import com.maino.evolve.optimizer.ScreenTimeoutController
import com.maino.evolve.storage.AndroidStorageScanner
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import okhttp3.Dispatcher as OkHttpDispatcher
import okhttp3.OkHttpClient
import com.maino.evolve.storage.StorageScanResult
import com.maino.evolve.terminal.ShizukuTerminal
import com.maino.evolve.terminal.RishBridge
import rikka.shizuku.Shizuku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var observationEnabled by mutableStateOf(false)
    private var optimizerOptions by mutableStateOf(emptyList<OptimizationPreference>())
    private var deviceHealth by mutableStateOf<DeviceHealthSnapshot?>(null)
    private lateinit var optimizerStore: OptimizerPreferences
    private lateinit var autonomousActionRepository: AutonomousActionRepository
    private var storageAudit by mutableStateOf<StorageScanResult?>(null)
    private var storageAuditStatus by mutableStateOf("No storage scan yet")
    private var storageScanning by mutableStateOf(false)
    private var storageScanJob: Job? = null
    private var appUsageAccessGranted by mutableStateOf(false)
    private var writeSettingsAccessGranted by mutableStateOf(false)
    private val storagePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it } || hasStoragePermission()) startSharedMediaScan()
        else storageAuditStatus = "Storage access not granted. You can still choose a folder manually."
    }
    private val storageDeleteLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            storageAuditStatus = "Android approved duplicate removal. Refreshing storage audit…"
            requestStorageScan()
        } else {
            storageAuditStatus = "Duplicate removal cancelled. No files were removed."
        }
    }
    private val storageFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) startFolderStorageScan(uri)
    }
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
        MapLibre.getInstance(applicationContext)
        val mapDispatcher = OkHttpDispatcher().apply {
            maxRequests = 4
            maxRequestsPerHost = 4
        }
        val mapHttpClient = OkHttpClient.Builder()
            .dispatcher(mapDispatcher)
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url.host == "tiles.openfreemap.org") {
                    chain.proceed(request.newBuilder()
                        .header("User-Agent", "MAINO-EVOLVE/0.2.0 (Android; offline-map)")
                        .build())
                } else {
                    chain.proceed(request)
                }
            }
            .build()
        HttpRequestUtil.setOkHttpClient(mapHttpClient)
        observationEnabled = getSharedPreferences("evolve_settings", MODE_PRIVATE).getBoolean("observation_enabled", false)
        optimizerStore = OptimizerPreferences(applicationContext)
        optimizerOptions = optimizerStore.load()
        deviceHealth = runCatching { AndroidDeviceHealthReader(this).read() }.getOrNull()
        appUsageAccessGranted = AppUsageObserver.hasUsageAccess(this)
        writeSettingsAccessGranted = ScreenTimeoutController.canWriteSettings(this)
        val database = EvolveDatabase.getInstance(applicationContext)
        val eventRepository = EventRepository(database.eventDao())
        val workflowRepository = WorkflowRepository(database.workflowDao())
        val genomeRepository = GenomeRepository(database.genomeDao())
        autonomousActionRepository = AutonomousActionRepository(database.autonomousActionDao())
        lifecycleScope.launch { eventRepository.pruneExpired() }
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
                            workflowRepository.saveFlow(result.flow)
                            Toast.makeText(this@MainActivity, "Imported: ${result.flow.name}", Toast.LENGTH_LONG).show()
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
                                            "nextStatementId" to result.header.nextStatementId.toString()
                                        )
                                    )
                                ),
                                sourceFormat = "LLAMALAB_FLO_OPAQUE",
                                sourceVersion = result.header.version.toString()
                            )
                            workflowRepository.saveFlow(flow)
                            Toast.makeText(this@MainActivity, "Automate .flo preserved. Native block decoding is still in development.", Toast.LENGTH_LONG).show()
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
            val autonomousActions by autonomousActionRepository.observeRecent().collectAsState(initial = emptyList())
            val genomes by genomeRepository.observeRecent().collectAsState(initial = emptyList())
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFB8A6FF),
                secondary = Color(0xFF75E3D1),
                background = Color(0xFF0A0B25),
                surface = Color(0xFF19163A)
            )) {
                EvolveDashboard(
                    events = events,
                    learningEvents = learningEvents,
                    totalEventCount = totalEventCount,
                    workflows = workflows,
                    autonomousActions = autonomousActions,
                    genomes = genomes,
                    onEvolve = { lifecycleScope.launch { genomeRepository.evolveFromDrafts(workflows) } },
                    observationEnabled = observationEnabled,
                    onObservationToggle = { enabled -> updateObservationEnabled(enabled) },
                    appUsageAccessGranted = appUsageAccessGranted,
                    onEnableAppAwareness = {
                        runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                            .onFailure { Toast.makeText(this@MainActivity, "Usage Access settings are unavailable.", Toast.LENGTH_LONG).show() }
                    },
                    optimizerSnapshot = deviceHealth,
                    optimizerPreferences = optimizerOptions,
                    onOptimizerPreferenceChanged = { preference ->
                        optimizerStore.setEnabled(preference.id, preference.enabled)
                        optimizerStore.setAutomatic(preference.id, preference.automatic)
                        optimizerOptions = optimizerStore.load()
                        if (preference.id == OptimizationId.SCREEN_TIMEOUT && preference.enabled && preference.automatic) {
                            if (ScreenTimeoutController.canWriteSettings(this@MainActivity)) {
                                applyOptimalScreenTimeout()
                            } else {
                                runCatching {
                                    startActivity(Intent(
                                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                        Uri.parse("package:$packageName")
                                    ))
                                }
                            }
                        }
                    },
                    writeSettingsAccessGranted = writeSettingsAccessGranted,
                    onRequestWriteSettings = {
                        runCatching {
                            startActivity(Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:$packageName")
                            ))
                        }.onFailure {
                            Toast.makeText(this@MainActivity, "System settings access is unavailable.", Toast.LENGTH_LONG).show()
                        }
                    },
                    onApplyScreenTimeout = { applyOptimalScreenTimeout() },
                    onOpenOptimizerSettings = { action ->
                        runCatching { startActivity(Intent(action)) }
                            .onFailure { Toast.makeText(this@MainActivity, "That settings page is unavailable on this Android build.", Toast.LENGTH_LONG).show() }
                    },
                    storageAudit = storageAudit,
                    storageAuditStatus = storageAuditStatus,
                    storageScanning = storageScanning,
                    onScanSharedMedia = { requestStorageScan() },
                    onCancelStorageScan = { cancelStorageScan() },
                    onSelectStorageFolder = { storageFolderLauncher.launch(null) },
                    onDeleteMediaDuplicates = { uris -> requestMediaDuplicateDeletion(uris) },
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
                    onDeleteAutonomousAction = { id ->
                        lifecycleScope.launch { autonomousActionRepository.delete(id) }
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
                    onRunAllDiagnostics = {
                        lifecycleScope.launch {
                            terminalOutput = "Running the built-in read-only diagnostic suite..."
                            val result = ShizukuTerminal().runAllDiagnostics(this@MainActivity)
                            terminalOutput = result.fold(
                                { rows -> rows.joinToString("\\n\\n") { ">>> ${it.command}\\n${it.output}" } },
                                { "DIAGNOSTIC SUITE ERROR: ${it.message}" }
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
        optimizerOptions = optimizerStore.load()
        deviceHealth = runCatching { AndroidDeviceHealthReader(this).read() }.getOrNull()
        appUsageAccessGranted = AppUsageObserver.hasUsageAccess(this)
        writeSettingsAccessGranted = ScreenTimeoutController.canWriteSettings(this)
        if (writeSettingsAccessGranted && optimizerOptions.any {
                it.id == OptimizationId.SCREEN_TIMEOUT && it.enabled && it.automatic
            }) {
            applyOptimalScreenTimeout()
        }
        if (observationEnabled) requestNotificationPermissionAndStart()
    }

    private fun hasStoragePermission(): Boolean {
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            else -> listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return permissions.any {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStorageScan() {
        if (hasStoragePermission()) {
            startSharedMediaScan()
            return
        }
        val permissions = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        storagePermissionLauncher.launch(permissions)
    }

    private fun applyOptimalScreenTimeout() {
        lifecycleScope.launch {
            val actionId = autonomousActionRepository.begin(
                actionType = "PHONE_OPTIMIZER",
                title = "Adaptive screen timeout",
                detail = "Applying the selected battery-aware timeout policy."
            )
            val snapshot = deviceHealth ?: runCatching { AndroidDeviceHealthReader(this@MainActivity).read() }.getOrNull()
            if (snapshot == null) {
                autonomousActionRepository.finish(actionId, "FAILED", "Device health is unavailable; no setting was changed.")
                Toast.makeText(this@MainActivity, "Device health is unavailable.", Toast.LENGTH_LONG).show()
                return@launch
            }
            ScreenTimeoutController.apply(this@MainActivity, snapshot)
                .onSuccess { applied ->
                    deviceHealth = AndroidDeviceHealthReader(this@MainActivity).read()
                    writeSettingsAccessGranted = ScreenTimeoutController.canWriteSettings(this@MainActivity)
                    autonomousActionRepository.finish(
                        actionId, "COMPLETE",
                        "Android confirmed screen timeout at ${applied / 1000} seconds."
                    )
                    Toast.makeText(this@MainActivity, "Screen timeout optimized to ${applied / 1000} seconds.", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    autonomousActionRepository.finish(actionId, "FAILED", "Setting was not changed: ${it.message}".take(1_000))
                    Toast.makeText(this@MainActivity, "Screen timeout was not changed: ${it.message}", Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun requestMediaDuplicateDeletion(uriStrings: List<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            storageAuditStatus = "System-approved duplicate removal requires Android 11 or newer."
            return
        }
        val uris = uriStrings.map(Uri::parse)
        if (uris.isEmpty() || uris.any { it.authority != "media" }) {
            storageAuditStatus = "This provider does not support the Android media deletion approval flow. No files were removed."
            return
        }
        runCatching {
            MediaStore.createDeleteRequest(contentResolver, uris)
        }.onSuccess { request ->
            storageDeleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            storageAuditStatus = "Could not prepare Android deletion approval: ${it.message}"
        }
    }

    private fun startSharedMediaScan() {
        storageScanJob?.cancel()
        storageScanJob = lifecycleScope.launch {
            storageScanning = true
            storageAuditStatus = "Scanning accessible photos, videos and shared files…"
            try {
                val result = AndroidStorageScanner().scanSharedMedia(this@MainActivity) { count ->
                    storageAuditStatus = "Scanned $count accessible items…"
                }
                storageAudit = result
                storageAuditStatus = if (result.scanLimitReached) {
                    "Partial scan complete — item limit reached"
                } else {
                    "Device media scan complete"
                }
            } catch (cancelled: CancellationException) {
                storageAuditStatus = "Storage scan cancelled."
            } catch (error: Exception) {
                storageAuditStatus = "Media scan failed: ${error.message}"
            } finally {
                storageScanning = false
                storageScanJob = null
            }
        }
    }

    private fun startFolderStorageScan(uri: Uri) {
        storageScanJob?.cancel()
        storageScanJob = lifecycleScope.launch {
            storageScanning = true
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            storageAuditStatus = "Scanning the folder you selected…"
            try {
                val result = AndroidStorageScanner().scanSelectedTree(this@MainActivity, uri) { count ->
                    storageAuditStatus = "Scanned $count items in selected folder…"
                }
                storageAudit = result
                storageAuditStatus = if (result.scanLimitReached) {
                    "Partial folder scan complete — item limit reached"
                } else {
                    "Folder scan complete"
                }
            } catch (cancelled: CancellationException) {
                storageAuditStatus = "Folder scan cancelled."
            } catch (error: Exception) {
                storageAuditStatus = "Folder scan failed: ${error.message}"
            } finally {
                storageScanning = false
                storageScanJob = null
            }
        }
    }

    private fun cancelStorageScan() {
        storageScanJob?.cancel()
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
