package com.maino.evolve.network

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Read-only Shizuku authorization gate.
 *
 * This class intentionally exposes no shell, process, Binder transaction, or command API.
 * Callers may select a user-facing fallback, but privileged execution remains outside this
 * feature until a separately reviewed, narrowly allowlisted UserService exists.
 */
enum class WifiRecoveryTier {
    SHIZUKU,
    ACCESSIBILITY,
    SETTINGS_PANEL
}

data class ShizukuAccessSnapshot(
    val binderAlive: Boolean,
    val permissionGranted: Boolean
) {
    val mayUseShizuku: Boolean
        get() = binderAlive && permissionGranted
}

object ShizukuAccessGate {
    /** Read the actual Shizuku state; binder failures fail closed. */
    fun snapshot(): ShizukuAccessSnapshot {
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (_: RuntimeException) {
            false
        }
        val permissionGranted = binderAlive && try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: RuntimeException) {
            false
        }
        return ShizukuAccessSnapshot(binderAlive, permissionGranted)
    }

    /**
     * Select the safest available recovery tier. A live Binder alone is never authorization.
     * The accessibility tier is used only when the service is already enabled by the user.
     */
    fun recoveryTier(
        access: ShizukuAccessSnapshot,
        accessibilityEnabled: Boolean
    ): WifiRecoveryTier = when {
        access.mayUseShizuku -> WifiRecoveryTier.SHIZUKU
        accessibilityEnabled -> WifiRecoveryTier.ACCESSIBILITY
        else -> WifiRecoveryTier.SETTINGS_PANEL
    }

    /** Testable fail-closed decision for a permission revocation or Binder death event. */
    fun mayExecutePrivilegedOperation(access: ShizukuAccessSnapshot): Boolean =
        access.binderAlive && access.permissionGranted
}
