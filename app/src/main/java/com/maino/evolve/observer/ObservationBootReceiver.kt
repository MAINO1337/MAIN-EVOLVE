package com.maino.evolve.observer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Restores only the foreground observation session the user had explicitly enabled
 * before reboot. The service still exposes its persistent notification and Stop action.
 */
class ObservationBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val enabled = context.getSharedPreferences("evolve_settings", Context.MODE_PRIVATE)
            .getBoolean("observation_enabled", false)
        if (!enabled) return
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DeviceObservationService::class.java)
                    .setAction(DeviceObservationService.ACTION_START)
            )
        }
    }
}
