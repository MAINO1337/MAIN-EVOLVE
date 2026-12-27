package com.maino.evolve.network

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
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

@RunWith(AndroidJUnit4::class)
class ShizukuRuntimeInstrumentedTest {
    private fun awaitLiveBinder(): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deadline = System.currentTimeMillis() + 20_000L
        while (System.currentTimeMillis() < deadline) {
            if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return context
            Thread.sleep(250L)
        }
        throw AssertionError("Official Shizuku server Binder did not become available on Android 14.")
    }

    private fun actualPermissionGranted(): Boolean =
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    @Test fun officialEmulatorServerHasLiveBinderAndReportsRealAppAuthorization() {
        awaitLiveBinder()
        val actual = ShizukuAccessGate.snapshot()
        assertTrue("A live Binder must be reflected by the access gate.", actual.binderAlive)
        assertEquals(actualPermissionGranted(), actual.permissionGranted)
        assertFalse(
            "The clean emulator must begin without pre-authorizing MAINO EVOLVE.",
            actual.permissionGranted
        )
        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(actual))
        assertEquals(
            WifiRecoveryTier.SETTINGS_PANEL,
            ShizukuAccessGate.recoveryTier(actual, accessibilityEnabled = false)
        )
    }

    @Test fun officialManagerGrantAndRevocationAreObservedAgainstTheLiveBinder() {
        val context = awaitLiveBinder()
        assertFalse("Test requires a clean, initially unauthorized app.", actualPermissionGranted())

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val permissionResult = CountDownLatch(1)
        val permissionValue = AtomicInteger(PackageManager.PERMISSION_DENIED)
        val listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                permissionValue.set(grantResult)
                permissionResult.countDown()
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        try {
            Shizuku.requestPermission(REQUEST_CODE)
            val allow = device.wait(Until.findObject(By.text("Allow")), UI_TIMEOUT_MS)
                ?: device.wait(Until.findObject(By.text("Allow all the time")), UI_TIMEOUT_MS)
            assertTrue(
                "Official Shizuku authorization confirmation UI did not appear.",
                allow != null
            )
            allow!!.click()
            assertTrue("Shizuku manager did not return a permission result.", permissionResult.await(15, TimeUnit.SECONDS))
            assertEquals(PackageManager.PERMISSION_GRANTED, permissionValue.get())

            val grantDeadline = System.currentTimeMillis() + 10_000L
            while (System.currentTimeMillis() < grantDeadline && !actualPermissionGranted()) {
                Thread.sleep(200L)
            }
            assertTrue("Actual Shizuku API_V23 authorization was not granted.", actualPermissionGranted())
            val granted = ShizukuAccessGate.snapshot()
            assertTrue(granted.binderAlive)
            assertTrue(granted.permissionGranted)
            assertTrue(ShizukuAccessGate.mayExecutePrivilegedOperation(granted))
            assertEquals(
                WifiRecoveryTier.SHIZUKU,
                ShizukuAccessGate.recoveryTier(granted, accessibilityEnabled = false)
            )

            // Revoke through the official Shizuku Manager application list. This is
            // intentionally not a local snapshot mutation or an Android app-op spoof.
            val managerIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_MANAGER_PACKAGE)
                ?: throw AssertionError("Official Shizuku Manager launcher activity is unavailable.")
            managerIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(managerIntent)
            assertTrue("Shizuku Manager did not open.", device.waitForWindowUpdate(SHIZUKU_MANAGER_PACKAGE, UI_TIMEOUT_MS))

            val managementEntry = findAndClick(device, listOf(
                "Apps", "Applications", "Manage applications", "Authorized applications"
            ))
            assertTrue("Could not navigate to Shizuku's application authorization list.", managementEntry)
            val appRow = device.wait(
                Until.findObject(By.text("MAINO EVOLVE")),
                UI_TIMEOUT_MS
            )
            assertTrue("MAINO EVOLVE was not listed by the official Shizuku Manager.", appRow != null)
            appRow!!.click()

            val revokeDeadline = System.currentTimeMillis() + 15_000L
            var revoked = false
            while (System.currentTimeMillis() < revokeDeadline) {
                val binder = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                val permission = runCatching { actualPermissionGranted() }.getOrDefault(true)
                if (binder && !permission) {
                    revoked = true
                    break
                }
                Thread.sleep(250L)
            }
            assertTrue("Official Shizuku Manager did not revoke API_V23 while Binder remained alive.", revoked)
            val afterRevocation = ShizukuAccessGate.snapshot()
            assertTrue("Binder must remain alive after authorization revocation.", afterRevocation.binderAlive)
            assertFalse("Revoked authorization must be reflected by Shizuku.checkSelfPermission().", afterRevocation.permissionGranted)
            assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(afterRevocation))
            assertEquals(
                WifiRecoveryTier.SETTINGS_PANEL,
                ShizukuAccessGate.recoveryTier(afterRevocation, accessibilityEnabled = false)
            )
            assertEquals(
                WifiRecoveryTier.ACCESSIBILITY,
                ShizukuAccessGate.recoveryTier(afterRevocation, accessibilityEnabled = true)
            )
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }

    private fun findAndClick(device: UiDevice, labels: List<String>): Boolean {
        val deadline = System.currentTimeMillis() + UI_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            for (label in labels) {
                val item = device.findObject(By.text(label))
                    ?: device.findObject(By.desc(label))
                if (item != null) {
                    item.click()
                    return true
                }
            }
            Thread.sleep(250L)
        }
        return false
    }

    private companion object {
        const val REQUEST_CODE = 9201
        const val UI_TIMEOUT_MS = 12_000L
        const val SHIZUKU_MANAGER_PACKAGE = "moe.shizuku.privileged.api"
    }
}
