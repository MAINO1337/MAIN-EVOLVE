package com.maino.evolve.compat

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Runtime compatibility layer for Android restrictions.
 *
 * This is an in-process patch: it selects a supported execution path while EVOLVE is active.
 * It does not modify Android framework policy, permissions, SELinux, signatures, or system images.
 * Direct privileged operations remain Shizuku UserService operations. When Android/OEM policy
 * rejects one, the only safe fallback for radio controls is an explicit system UI hand-off.
 */
class AndroidRestrictionPatchEngine(context: Context) {
    private val context = context

    data class PatchSession(
        val active: Boolean,
        val sdk: Int,
        val manufacturer: String,
        val model: String,
        val shizukuRequired: Boolean,
        val status: String
    )

    @Volatile
    private var session: PatchSession? = null

    fun activate(shizukuReady: Boolean): PatchSession {
        val active = AndroidRestrictionPatchPolicy.mayExposeFullCapabilityMode(shizukuReady)
        return PatchSession(
            active = active,
            sdk = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            shizukuRequired = true,
            status = AndroidRestrictionPatchPolicy.sessionState(shizukuReady).name
        ).also { session = it }
    }

    fun currentSession(): PatchSession? = session

    fun deactivate() {
        session = null
    }

    /**
     * Opens Android's own connectivity panel after a direct Shizuku operation is denied or
     * cannot be verified. This is an explicit user-mediated fallback, not a fake success.
     */
    fun requestWifiUserAction(): Boolean = runCatching {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun requestBluetoothUserAction(): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)
}
