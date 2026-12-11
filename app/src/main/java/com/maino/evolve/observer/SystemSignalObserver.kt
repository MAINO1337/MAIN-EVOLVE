package com.maino.evolve.observer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Collects basic power/display signals while the user-enabled observation service is running. */
class SystemSignalObserver(context: Context, private val repository: EventRepository) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registered = AtomicBoolean(false)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra("level", -1)
                    val scale = intent.getIntExtra("scale", -1)
                    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
                    val plugged = intent.getIntExtra("plugged", 0) != 0
                    record("BATTERY_STATE", "Battery=$percent%; external-power=$plugged", "percent=$percent;plugged=$plugged")
                }
                Intent.ACTION_POWER_CONNECTED -> record("POWER_CONNECTED", "External power connected.")
                Intent.ACTION_POWER_DISCONNECTED -> record("POWER_DISCONNECTED", "External power disconnected.")
                Intent.ACTION_SCREEN_ON -> record("SCREEN_ON", "Display turned on.")
                Intent.ACTION_SCREEN_OFF -> record("SCREEN_OFF", "Display turned off.")
            }
        }
    }

    fun start() {
        if (!registered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        try {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            record("SYSTEM_OBSERVER_STARTED", "Power/display observation started while app is active.")
        } catch (error: RuntimeException) {
            registered.set(false)
            record("SYSTEM_OBSERVER_ERROR", "System observer could not start: " + error.javaClass.simpleName)
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        try { appContext.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) { }
    }

    private fun record(type: String, summary: String, attributes: String = "") {
        scope.launch { repository.record(type, "AndroidSystemBroadcast", summary, attributes) }
    }
}
