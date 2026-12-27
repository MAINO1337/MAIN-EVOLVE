package com.maino.evolve.network

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import rikka.shizuku.Shizuku

@RunWith(AndroidJUnit4::class)
class ShizukuRuntimeInstrumentedTest {
    @Test fun officialEmulatorServerHasLiveBinderAndReportsRealAppAuthorization() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deadline = System.currentTimeMillis() + 20_000L
        var binderAlive = false
        while (System.currentTimeMillis() < deadline && !binderAlive) {
            binderAlive = try {
                Shizuku.pingBinder()
            } catch (_: RuntimeException) {
                false
            }
            if (!binderAlive) Thread.sleep(250L)
        }

        assertTrue(
            "Shizuku server Binder did not become available. The emulator setup must start the official server.",
            binderAlive
        )

        val actualPermissionGranted =
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        val actual = ShizukuAccessGate.snapshot()
        assertTrue("A live Binder must be reflected by the access gate.", actual.binderAlive)
        assertEquals(actualPermissionGranted, actual.permissionGranted)
        assertEquals(
            actualPermissionGranted,
            ShizukuAccessGate.mayExecutePrivilegedOperation(actual)
        )
        // This CI setup deliberately does not grant Shizuku permission to the app.
        // If an authorization is present from an unexpected source, fail rather than
        // silently treating a pre-authorized emulator as a clean-denial fallback test.
        assertFalse(
            "CI emulator unexpectedly pre-authorized MAINO EVOLVE; no Shizuku permission grant is allowed in setup.",
            actualPermissionGranted
        )
        assertEquals(
            WifiRecoveryTier.SETTINGS_PANEL,
            ShizukuAccessGate.recoveryTier(actual.copy(permissionGranted = false), accessibilityEnabled = false)
        )
        assertTrue(context.packageName.isNotBlank())
    }

    @Test fun simulatedPermissionRevocationFallsBackWhileBinderRemainsLive() {
        val live = ShizukuAccessSnapshot(binderAlive = true, permissionGranted = true)
        val revoked = live.copy(permissionGranted = false)

        assertTrue(ShizukuAccessGate.mayExecutePrivilegedOperation(live))
        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(revoked))
        assertEquals(
            WifiRecoveryTier.SETTINGS_PANEL,
            ShizukuAccessGate.recoveryTier(revoked, accessibilityEnabled = false)
        )
        assertEquals(
            WifiRecoveryTier.ACCESSIBILITY,
            ShizukuAccessGate.recoveryTier(revoked, accessibilityEnabled = true)
        )
    }
}
