package com.maino.evolve.network

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val SHIZUKU_REQUEST_CODE = 9201
private const val SHIZUKU_UI_TIMEOUT_MS = 12_000L

private fun awaitLiveShizukuBinder() {
    val deadline = System.currentTimeMillis() + 20_000L
    while (System.currentTimeMillis() < deadline) {
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
        Thread.sleep(250L)
    }
    throw AssertionError("Official Shizuku server Binder did not become available on Android 14.")
}

private fun actualShizukuPermissionGranted(): Boolean =
    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

@RunWith(AndroidJUnit4::class)
class ShizukuRuntimeInstrumentedTest {
    @Test fun officialEmulatorServerHasLiveBinderAndReportsActualAuthorizationState() {
        awaitLiveShizukuBinder()
        val actual = ShizukuAccessGate.snapshot()
        assertTrue("Official Shizuku Binder must be live.", actual.binderAlive)
        assertEquals(actualShizukuPermissionGranted(), actual.permissionGranted)
        assertEquals(
            actual.permissionGranted,
            ShizukuAccessGate.mayExecutePrivilegedOperation(actual)
        )
        val expectedTier = if (actual.permissionGranted) {
            WifiRecoveryTier.SHIZUKU
        } else {
            WifiRecoveryTier.SETTINGS_PANEL
        }
        assertEquals(expectedTier, ShizukuAccessGate.recoveryTier(actual, accessibilityEnabled = false))
    }

    @Test fun officialManagerGrantIsObservedAgainstTheLiveBinder() {
        awaitLiveShizukuBinder()
        assertFalse(
            "The disposable Android 14 emulator must start with MAINO EVOLVE unauthorized.",
            actualShizukuPermissionGranted()
        )

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val permissionResult = CountDownLatch(1)
        val permissionValue = AtomicInteger(PackageManager.PERMISSION_DENIED)
        val listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_REQUEST_CODE) {
                permissionValue.set(grantResult)
                permissionResult.countDown()
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        try {
            Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
            val allow = device.wait(
                Until.findObject(By.text("Allow")),
                SHIZUKU_UI_TIMEOUT_MS
            ) ?: device.wait(
                Until.findObject(By.text("Allow all the time")),
                SHIZUKU_UI_TIMEOUT_MS
            )
            assertTrue("Official Shizuku permission confirmation UI did not appear.", allow != null)
            allow!!.click()
            assertTrue(
                "Shizuku Manager did not return the permission result.",
                permissionResult.await(15, TimeUnit.SECONDS)
            )
            assertEquals(PackageManager.PERMISSION_GRANTED, permissionValue.get())

            val deadline = System.currentTimeMillis() + 10_000L
            while (System.currentTimeMillis() < deadline && !actualShizukuPermissionGranted()) {
                Thread.sleep(200L)
            }
            assertTrue("Shizuku API_V23 authorization was not actually granted.", actualShizukuPermissionGranted())
            val granted = ShizukuAccessGate.snapshot()
            assertTrue(granted.binderAlive)
            assertTrue(granted.permissionGranted)
            assertTrue(ShizukuAccessGate.mayExecutePrivilegedOperation(granted))
            assertEquals(
                WifiRecoveryTier.SHIZUKU,
                ShizukuAccessGate.recoveryTier(granted, accessibilityEnabled = false)
            )
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }
}

/**
 * Run only after the host-side CI controller revokes MAINO EVOLVE in the official
 * Shizuku Manager. It must be a separate instrumentation invocation because Shizuku
 * force-stops an app when its authorization is revoked.
 */
@RunWith(AndroidJUnit4::class)
class ShizukuRevocationPostCheckTest {
    @Test fun actualManagerRevocationFallsBackAfterFreshProcessRestart() {
        awaitLiveShizukuBinder()
        assertFalse(
            "Shizuku Manager revocation must be visible to a fresh MAINO EVOLVE process.",
            actualShizukuPermissionGranted()
        )
        val revoked = ShizukuAccessGate.snapshot()
        assertTrue("The Shizuku server Binder must remain alive after revocation.", revoked.binderAlive)
        assertFalse("Revoked API_V23 authorization must fail closed.", revoked.permissionGranted)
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
