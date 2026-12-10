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
import androidx.core.app.ServiceCompat
import com.maino.evolve.MainActivity
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.EvolveDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * User-started foreground observer. It deliberately exposes an ongoing notification
 * and a stop action; Android/OEM policy may still terminate the process.
 */
class ObservationService : Service() {
    private lateinit var networkObserver: NetworkObserver
    private lateinit var systemSignalObserver: SystemSignalObserver
    private lateinit var runtime: ApprovedAutomationRuntime
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        runtime = ApprovedAutomationRuntimeFactory.create(applicationContext)
        val database = EvolveDatabase.getInstance(applicationContext)
        val repository = EventRepository(database.eventDao()) { event ->
            runtime.coordinator.dispatch(event)
        }
        serviceScope.launch {
            runtime.executionRepository.recoverInterrupted()
            runtime.executionRepository.prune()
        }
        networkObserver = NetworkObserver(applicationContext, repository)
        systemSignalObserver = SystemSignalObserver(applicationContext, repository)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopObservation()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        networkObserver.start()
        systemSignalObserver.start()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopObservation()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopObservation() {
        if (::networkObserver.isInitialized) networkObserver.stop()
        if (::systemSignalObserver.isInitialized) systemSignalObserver.stop()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Autonomous observation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status for user-enabled local habit observation."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ObservationService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            OPEN_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("MAINO EVOLVE is observing")
            .setContentText("Local device signals are being analysed. Tap Stop to pause.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "STOP OBSERVATION", stopPendingIntent)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.maino.evolve.action.STOP_OBSERVATION"
        private const val CHANNEL_ID = "maino_evolve_observation"
        private const val NOTIFICATION_ID = 7401
        private const val STOP_REQUEST_CODE = 7402
        private const val OPEN_REQUEST_CODE = 7403
    }
}
