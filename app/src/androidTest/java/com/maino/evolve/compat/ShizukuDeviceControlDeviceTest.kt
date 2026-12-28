package com.maino.evolve.compat

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real-device Shizuku integration tests.
 *
 * CI installs the official pinned Shizuku Manager, starts its documented
 * libshizuku.so ADB-shell service, then this class requests and accepts the
 * real Shizuku permission confirmation UI. No pm grant, permission-state
 * injection, fake Binder, or mocked UserService is used.
 *
 * Radio mutation tests are enabled only on the disposable CI emulator and
 * restore the original state in a finally block.
 */
@RunWith(AndroidJUnit4::class)
class ShizukuDeviceControlDeviceTest {
    companion object {
        private const val REQUEST_CODE = 7401
        private const val BINDER_TIMEOUT_MS = 30_000L
        private const val PERMISSION_TIMEOUT_MS = 20_000L

        @BeforeClass
        @JvmStatic
        fun authorizeRealShizukuPermissionThroughManagerUi() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BINDER_TIMEOUT_MS)
            while (!Shizuku.pingBinder() && System.nanoTime() < deadline) {
                Thread.sleep(250)
            }
            assertTrue(
                "Shizuku Binder did not become available. Check CI installation/startup diagnostics.",
                Shizuku.pingBinder()
            )

            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                val result = AtomicInteger(PackageManager.PERMISSION_DENIED)
                val callback = CountDownLatch(1)
                val listener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                    if (requestCode == REQUEST_CODE) {
                        result.set(grantResult)
                        callback.countDown()
                    }
                }
                Shizuku.addRequestPermissionResultListener(listener)
                try {
                    Shizuku.requestPermission(REQUEST_CODE)
                    val device = UiDevice.getInstance(instrumentation)
                    // Shizuku Manager v13.6.0 uses android.R.id.button1 for
                    // its positive action, labelled "Allow all the time".
                    // Match the stable framework resource ID, not the old exact
                    // "Allow" label which does not exist in the pinned Manager UI.
                    val allow = device.wait(
                        Until.findObject(By.res("android:id/button1")),
                        PERMISSION_TIMEOUT_MS
                    )
                    assertNotNull(
                        "Shizuku's real permission confirmation UI did not expose android.R.id.button1. " +
                            "Foreground package: ${device.currentPackageName}",
                        allow
                    )
                    assertTrue(
                        "Shizuku positive-action label was unexpected: ${allow?.text}",
                        allow!!.text.contains("allow", ignoreCase = true)
                    )
                    allow.click()
                    assertTrue(
                        "Shizuku permission callback did not arrive after the UI consent action.",
                        callback.await(PERMISSION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    )
                    assertEquals(
                        "Shizuku Manager did not grant MAINO EVOLVE's requested permission.",
                        PackageManager.PERMISSION_GRANTED,
                        result.get()
                    )
                } finally {
                    Shizuku.removeRequestPermissionResultListener(listener)
                }
            }

            assertEquals(
                "MAINO EVOLVE is not authorised by Shizuku after the real confirmation flow.",
                PackageManager.PERMISSION_GRANTED,
                Shizuku.checkSelfPermission()
            )
            assertEquals(
                "CI must use the ADB-shell Shizuku backend, not root or a fabricated identity.",
                2000,
                Shizuku.getUid()
            )
        }
    }

    private fun requireAuthorisedShizuku() {
        assertEquals(
            "Shizuku must be running and MAINO EVOLVE must be explicitly authorised.",
            ShizukuState.READY,
            ShizukuTerminal().state()
        )
    }

    private fun engine(): AndroidCompatibilityEngine {
        requireAuthorisedShizuku()
        return AndroidCompatibilityEngine(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
    }

    @Test
    fun shizukuPermissionIsGrantedAndProductionUserServiceBindsThroughBinder() = runBlocking {
        requireAuthorisedShizuku()
        val engine = AndroidCompatibilityEngine(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        try {
            val info = engine.runtimeInfo()
            assertEquals("UserService must run as the ADB shell identity.", 2000, info.uid)
            assertEquals("UserService must run on the target Android release.", android.os.Build.VERSION.SDK_INT, info.sdk)
            assertEquals(android.os.Build.VERSION.RELEASE, info.release)
            assertNotNull(info.manufacturer)
            assertTrue(info.manufacturer.isNotBlank())
            assertTrue(info.model.isNotBlank())
            assertTrue(info.selinuxContext.isNotBlank())
        } finally {
            engine.close()
        }
    }

    @Test
    fun productionClientReadsAnAllowListedSettingThroughBinder() = runBlocking {
        val engine = engine()
        try {
            val brightness = engine.readSetting("system", "screen_brightness")
            assertFalseError(brightness)
            assertTrue("Read result must respect the UserService output cap", brightness.length <= 500)
        } finally {
            engine.close()
        }
    }

    @Test
    fun productionClientCanCloseAndRebindWithoutStaleConnectionState() = runBlocking {
        // Repeated client teardown must detach callbacks without killing the
        // shared non-daemon UserService or racing Shizuku's Binder-death cache.
        repeat(3) { cycle ->
            val engine = engine()
            try {
                val info = engine.runtimeInfo()
                assertEquals("Cycle $cycle must bind with the ADB-shell identity.", 2000, info.uid)
                assertEquals(android.os.Build.VERSION.SDK_INT, info.sdk)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun allowListedSettingsWriteIsVerifiedByReadBackWithoutChangingValue() = runBlocking {
        val engine = engine()
        try {
            val original = engine.readSetting("global", "animator_duration_scale")
            val numeric = original.toFloatOrNull()
            assertTrue(
                "Cannot safely preserve an unrecognised animation scale: $original",
                numeric != null && numeric in 0f..10f
            )

            val result = engine.writeSetting("global", "animator_duration_scale", original)
            assertTrue("Same-value settings write was not verified: ${result.message}", result.success)
            assertEquals(original, result.afterState)
            assertEquals(original, engine.readSetting("global", "animator_duration_scale"))
        } finally {
            engine.close()
        }
    }

    @Test
    fun productionClientReturnsRecognisedWifiAndBluetoothStates() = runBlocking {
        val engine = engine()
        try {
            val wifi = engine.getWifiState()
            val bluetooth = engine.getBluetoothState()
            assertTrue("Unrecognised Wi-Fi output: $wifi", wifi in setOf("ENABLED", "DISABLED"))
            assertTrue("Unrecognised Bluetooth output: $bluetooth", bluetooth in setOf("ENABLED", "DISABLED"))
        } finally {
            engine.close()
        }
    }

    @Test
    fun wifiToggleRoundTripRestoresOriginalStateOnDisposableEmulator() = runBlocking {
        assertTrue(
            "Radio mutation is restricted to the disposable CI emulator.",
            InstrumentationRegistry.getArguments().getString("allowRadioToggle") == "true"
        )
        val engine = engine()
        var original: String? = null
        try {
            original = engine.getWifiState()
            assertTrue("Cannot safely restore an unknown initial Wi-Fi state: $original", original in setOf("ENABLED", "DISABLED"))
            val targetEnabled = original != "ENABLED"
            val changed = engine.setWifiEnabled(targetEnabled)
            assertTrue("Wi-Fi change was not independently verified: ${changed.message}", changed.success)
            assertEquals(if (targetEnabled) "ENABLED" else "DISABLED", changed.afterState)
        } finally {
            try {
                if (original in setOf("ENABLED", "DISABLED")) {
                    val current = engine.getWifiState()
                    if (current != original) {
                        val restored = engine.setWifiEnabled(original == "ENABLED")
                        assertTrue("Wi-Fi restoration failed: ${restored.message}", restored.success)
                    }
                    assertEquals(original, engine.getWifiState())
                }
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun bluetoothToggleRoundTripRestoresOriginalStateOnDisposableEmulator() = runBlocking {
        assertTrue(
            "Radio mutation is restricted to the disposable CI emulator.",
            InstrumentationRegistry.getArguments().getString("allowRadioToggle") == "true"
        )
        val engine = engine()
        var original: String? = null
        try {
            original = engine.getBluetoothState()
            assertTrue(
                "Cannot safely restore an unknown initial Bluetooth state: $original",
                original in setOf("ENABLED", "DISABLED")
            )
            val targetEnabled = original != "ENABLED"
            val changed = engine.setBluetoothEnabled(targetEnabled)
            assertTrue("Bluetooth change was not independently verified: ${changed.message}", changed.success)
            assertEquals(if (targetEnabled) "ENABLED" else "DISABLED", changed.afterState)
        } finally {
            try {
                if (original in setOf("ENABLED", "DISABLED")) {
                    val current = engine.getBluetoothState()
                    if (current != original) {
                        val restored = engine.setBluetoothEnabled(original == "ENABLED")
                        assertTrue("Bluetooth restoration failed: ${restored.message}", restored.success)
                    }
                    assertEquals(original, engine.getBluetoothState())
                }
            } finally {
                engine.close()
            }
        }
    }

    private fun assertFalseError(value: String) {
        assertTrue("Allow-listed setting read failed: $value", !value.startsWith("ERROR:"))
    }
}
