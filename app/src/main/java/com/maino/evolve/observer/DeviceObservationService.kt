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

/**
 * User-controlled foreground observation. A persistent notification makes
 * collection visible and provides an immediate Stop control.
 */
class DeviceObservationService : Service() {
    private lateinit var networkObserver: NetworkObserver
    private lateinit var systemSignalObserver: SystemSignalObserver
    private lateinit var usageActivityObserver: UsageActivityObserver

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val repository = EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao())
        networkObserver = NetworkObserver(applicationContext, repository)
        systemSignalObserver = SystemSignalObserver(applicationContext, repository)
        usageActivityObserver = UsageActivityObserver(applicationContext, repository)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                .putBoolean(OBSERVATION_ENABLED, false).apply()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        if (!ObservationLifecyclePolicy.shouldStart(
                savedConsent = preferences.getBoolean(OBSERVATION_ENABLED, false),
                action = intent?.action
            )
        ) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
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
            val appUsageEnabled = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getBoolean(APP_ACTIVITY_OBSERVATION_ENABLED, false)
            if (appUsageEnabled) usageActivityObserver.start() else usageActivityObserver.stop()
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
        if (::networkObserver.isInitialized) networkObserver.stop()
        if (::systemSignalObserver.isInitialized) systemSignalObserver.stop()
        if (::usageActivityObserver.isInitialized) usageActivityObserver.close()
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
            .setContentText("Device signals and optional app-package context. Tap Stop to pause.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "MAINO EVOLVE records local device signals. If the optional Usage Access feature is enabled, it also records app package names on foreground resume. It does not capture screen content, activity names, keystrokes, notifications or messages."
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
        private const val APP_ACTIVITY_OBSERVATION_ENABLED = "app_activity_observation_enabled"
    }
}
