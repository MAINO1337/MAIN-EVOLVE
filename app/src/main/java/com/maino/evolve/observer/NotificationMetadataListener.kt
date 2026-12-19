package com.maino.evolve.observer

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.engine.WorkflowEventRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional notification-arrival signal provider.
 *
 * Records package/category metadata only. It deliberately never reads notification
 * title, text, extras, actions, conversation content, or person data.
 * Android requires the user to enable Notification access in system settings.
 */
class NotificationMetadataListener : NotificationListenerService() {
    private val listenerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var events: EventRepository

    override fun onListenerConnected() {
        super.onListenerConnected()
        events = EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao()) { type, attributes ->
            WorkflowEventRouter.route(applicationContext, type, attributes)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!::events.isInitialized || sbn.packageName == packageName) return
        val safePackage = sbn.packageName.take(255)
        val safeCategory = (sbn.notification.category ?: "uncategorized")
            .filter { it.isLetterOrDigit() || it in "._-" }
            .take(80)
        val attributes = "packageName=$safePackage;category=$safeCategory"
        listenerScope.launch {
            runCatching {
                events.record(
                    type = "NOTIFICATION_RECEIVED",
                    source = "NotificationListener",
                    summary = "Notification arrival from $safePackage",
                    attributes = attributes
                )
            }
        }
    }

    override fun onDestroy() {
        listenerScope.cancel()
        super.onDestroy()
    }
}
