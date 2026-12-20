package com.maino.evolve.observer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.WorkflowApprovalRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * User-controlled foreground observation. A persistent notification makes
 * collection visible and provides an immediate Stop control.
 */
class DeviceObservationService : Service() {
    private lateinit var repository: EventRepository
    private lateinit var approvalRepository: WorkflowApprovalRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var networkObserver: NetworkObserver
    private lateinit var systemSignalObserver: SystemSignalObserver
    private lateinit var usageStatsObserver: UsageStatsObserver
    private lateinit var motionObserver: MotionObserver
    private var motionDemandJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val database = EvolveDatabase.getInstance(applicationContext)
        repository = EventRepository(database.eventDao()) { type, attributes ->
            com.maino.evolve.engine.WorkflowEventRouter.route(applicationContext, type, attributes)
        }
        approvalRepository = WorkflowApprovalRepository(database)
        networkObserver = NetworkObserver(applicationContext, repository)
        systemSignalObserver = SystemSignalObserver(applicationContext, repository)
        usageStatsObserver = UsageStatsObserver(applicationContext, repository)
        motionObserver = MotionObserver(applicationContext, repository)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            val captureWasEnabled = preferences.getBoolean(TASK_CAPTURE_ENABLED, false)
            preferences.edit()
                .putBoolean(OBSERVATION_ENABLED, false)
                .putBoolean(TASK_CAPTURE_ENABLED, false)
                .apply()
            if (captureWasEnabled) {
                serviceScope.launch {
                    repository.record("TASK_CAPTURE_STOPPED", "AutomateThis",
                        "Task capture ended because the observation service was stopped.")
                    withContext(Dispatchers.Main) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }

        return try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            networkObserver.start()
            systemSignalObserver.start()
            usageStatsObserver.start()
            monitorMotionTriggerDemand()
            START_STICKY
        } catch (_: SecurityException) {
            stopSelf(startId)
            START_NOT_STICKY
        } catch (_: IllegalStateException) {
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    /**
     * Motion sensors are demand-driven: collect only while at least one current,
     * explicitly approved workflow contains a motion trigger. Room invalidation
     * updates this decision after workflow edits, approvals and revocations.
     */
    private fun monitorMotionTriggerDemand() {
        if (motionDemandJob?.isActive == true) return
        motionDemandJob = serviceScope.launch {
            EvolveDatabase.getInstance(applicationContext).workflowDao()
                .observeAll()
                .map { records ->
                    var required = false
                    for (record in records) {
                        if (record.status != "APPROVED" ||
                            !approvalRepository.isApprovedAndCurrent(record.id)
                        ) continue
                        val flow = runCatching {
                            AutomationFlowCodec.decode(record.steps)
                        }.getOrNull() ?: continue
                        if (MotionObservationDemand.isRequired(flow)) {
                            required = true
                            break
                        }
                    }
                    required
                }
                .distinctUntilChanged()
                .collect { required ->
                    if (required) motionObserver.start() else motionObserver.stop()
                }
        }
    }

    override fun onDestroy() {
        motionDemandJob?.cancel()
        if (::networkObserver.isInitialized) networkObserver.close()
        if (::systemSignalObserver.isInitialized) systemSignalObserver.close()
        if (::usageStatsObserver.isInitialized) usageStatsObserver.close()
        if (::motionObserver.isInitialized) motionObserver.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MAINO EVOLVE observation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status and controls for local device observation."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, DeviceObservationService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("MAINO EVOLVE observation active")
            .setContentText("Local device signals; optional sensors run only for approved triggers. Tap Stop to pause.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "MAINO EVOLVE records permitted device-state signals and, only with Usage Access, package-level app foreground transitions locally. Motion sensors run only while a current, approved workflow requires a motion trigger. It does not capture screen content, keystrokes, notifications or messages."
            ))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop observation", stopPendingIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.maino.evolve.action.START_OBSERVATION"
        const val ACTION_STOP = "com.maino.evolve.action.STOP_OBSERVATION"
        private const val CHANNEL_ID = "maino_evolve_observation"
        private const val NOTIFICATION_ID = 7301
        private const val STOP_REQUEST_CODE = 7302
        private const val PREFERENCES = "evolve_settings"
        private const val OBSERVATION_ENABLED = "observation_enabled"
        private const val TASK_CAPTURE_ENABLED = "task_capture_enabled"
    }
}
