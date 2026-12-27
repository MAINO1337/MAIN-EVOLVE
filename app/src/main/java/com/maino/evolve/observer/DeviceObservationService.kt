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
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.WifiSessionJournal
import com.maino.evolve.network.PersistentWifiController
import com.maino.evolve.network.PortalAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** User-controlled foreground observation and optional Wi-Fi recovery monitoring. */
class DeviceObservationService : Service() {
    private lateinit var networkObserver: NetworkObserver
    private lateinit var systemSignalObserver: SystemSignalObserver
    private lateinit var usageActivityObserver: UsageActivityObserver
    private lateinit var sessionJournal: WifiSessionJournal
    private var wifiController: PersistentWifiController? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createNotificationChannel()
        val database = EvolveDatabase.getInstance(applicationContext)
        val repository = EventRepository(database.eventDao())
        sessionJournal = WifiSessionJournal(database.wifiSessionDao())
        networkObserver = NetworkObserver(applicationContext, repository)
        systemSignalObserver = SystemSignalObserver(applicationContext, repository)
        usageActivityObserver = UsageActivityObserver(applicationContext, repository)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        if (intent?.action == ACTION_STOP) {
            preferences.edit()
                .putBoolean(OBSERVATION_ENABLED, false)
                .putBoolean(WIFI_PERSISTENCE_ENABLED, false)
                .apply()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val observationRequested = preferences.getBoolean(OBSERVATION_ENABLED, false)
        val wifiPersistenceRequested = preferences.getBoolean(WIFI_PERSISTENCE_ENABLED, false)
        if (!observationRequested && !wifiPersistenceRequested) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        return try {
            val notification = buildNotification(observationRequested, wifiPersistenceRequested)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            if (observationRequested) {
                networkObserver.start()
                systemSignalObserver.start()
            } else {
                networkObserver.stop()
                systemSignalObserver.stop()
            }
            val appUsageEnabled = observationRequested &&
                preferences.getBoolean(APP_ACTIVITY_OBSERVATION_ENABLED, false)
            if (appUsageEnabled) usageActivityObserver.start() else usageActivityObserver.stop()

            if (wifiPersistenceRequested) {
                if (wifiController == null) {
                    wifiController = PersistentWifiController(
                        context = applicationContext,
                        onSessionValidated = { timestamp ->
                            serviceScope.launch { sessionJournal.onValidated(timestamp) }
                            PortalAccessibilityService.dismissPortalIfValidated()
                        },
                        onSessionEnded = { reason, timestamp ->
                            serviceScope.launch { sessionJournal.onEnded(reason, timestamp) }
                        }
                    ).also { it.start() }
                }
            } else {
                wifiController?.close()
                wifiController = null
                serviceScope.launch { sessionJournal.onEnded("WIFI_MONITOR_DISABLED", System.currentTimeMillis()) }
            }
            START_STICKY
        } catch (_: SecurityException) {
            stopSelf(startId)
            START_NOT_STICKY
        } catch (_: IllegalStateException) {
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        if (::networkObserver.isInitialized) networkObserver.stop()
        if (::systemSignalObserver.isInitialized) systemSignalObserver.stop()
        if (::usageActivityObserver.isInitialized) usageActivityObserver.close()
        wifiController?.close()
        wifiController = null
        if (::sessionJournal.isInitialized) {
            serviceScope.launch {
                try {
                    sessionJournal.onEnded("MONITOR_SERVICE_STOPPED", System.currentTimeMillis())
                } finally {
                    serviceScope.cancel()
                }
            }
        } else {
            serviceScope.cancel()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "MAINO EVOLVE monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Visible status and controls for user-enabled local monitoring."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(observation: Boolean, wifiPersistence: Boolean): Notification {
        val stopIntent = Intent(this, DeviceObservationService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this, STOP_REQUEST_CODE, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val activeFeatures = buildList {
            if (observation) add("device signals")
            if (wifiPersistence) add("saved Wi-Fi recovery and session health")
        }.joinToString(" and ")
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("MAINO EVOLVE monitoring active")
            .setContentText(activeFeatures)
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Enabled by the user: $activeFeatures. Wi-Fi recovery uses Android's public saved-network APIs. Tap Stop to pause all monitoring."
            ))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop monitoring", stopPendingIntent)
            .build()
    }

    companion object {
        @Volatile private var activeInstance: DeviceObservationService? = null

        /** Request an immediate Wi-Fi-bound probe after a user-approved portal step. */
        fun requestImmediateWifiProbe() {
            activeInstance?.wifiController?.requestImmediateProbe()
        }

        const val ACTION_START = "com.maino.evolve.action.START_OBSERVATION"
        const val ACTION_STOP = "com.maino.evolve.action.STOP_OBSERVATION"
        private const val CHANNEL_ID = "maino_evolve_observation"
        private const val NOTIFICATION_ID = 7301
        private const val STOP_REQUEST_CODE = 7302
        private const val PREFERENCES = "evolve_settings"
        private const val OBSERVATION_ENABLED = "observation_enabled"
        private const val APP_ACTIVITY_OBSERVATION_ENABLED = "app_activity_observation_enabled"
        private const val WIFI_PERSISTENCE_ENABLED = "wifi_persistence_enabled"
    }
}
