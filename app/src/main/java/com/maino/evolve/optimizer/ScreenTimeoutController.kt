package com.maino.evolve.optimizer

import android.content.Context
import android.provider.Settings

object ScreenTimeoutController {
    const val DEFAULT_TIMEOUT_MILLIS = 60_000
    const val LOW_BATTERY_TIMEOUT_MILLIS = 30_000

    fun canWriteSettings(context: Context): Boolean =
        Settings.System.canWrite(context.applicationContext)

    fun optimalTimeout(snapshot: DeviceHealthSnapshot): Int =
        if (snapshot.batteryPercent != null && snapshot.batteryPercent <= 20 && !snapshot.isCharging) {
            LOW_BATTERY_TIMEOUT_MILLIS
        } else {
            DEFAULT_TIMEOUT_MILLIS
        }

    fun apply(context: Context, snapshot: DeviceHealthSnapshot): Result<Int> = runCatching {
        val app = context.applicationContext
        check(canWriteSettings(app)) { "Android Modify System Settings access is required." }
        val target = optimalTimeout(snapshot)
        check(Settings.System.putInt(
            app.contentResolver,
            Settings.System.SCREEN_OFF_TIMEOUT,
            target
        )) { "Android rejected the screen-timeout change." }
        val verified = Settings.System.getInt(
            app.contentResolver,
            Settings.System.SCREEN_OFF_TIMEOUT,
            -1
        )
        check(verified == target) { "Screen-timeout verification did not match the requested value." }
        verified
    }
}
