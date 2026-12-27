package com.maino.evolve.compat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device Shizuku integration tests.
 *
 * These tests bind the production client to the real Shizuku UserService. They are
 * intentionally skipped when Shizuku is absent/not authorised (normal CI emulator).
 * Radio mutation tests require the explicit instrumentation argument
 * allowRadioToggle=true and restore the original state in a finally block.
 */
@RunWith(AndroidJUnit4::class)
class ShizukuDeviceControlDeviceTest {
    private fun requireAuthorisedShizuku() {
        assumeTrue(
            "Install/start Shizuku and authorise MAINO EVOLVE to run device integration tests.",
            ShizukuTerminal().state() == ShizukuState.READY
        )
    }

    private fun engine(): AndroidCompatibilityEngine {
        requireAuthorisedShizuku()
        return AndroidCompatibilityEngine(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
    }

    @Test
    fun productionClientBindsRealUserServiceAndReportsThisDevice() = runBlocking {
        val engine = engine()
        try {
            val info = engine.runtimeInfo()
            assertTrue("UserService UID must be reported", info.uid >= 0)
            assertEquals("UserService must run on the target Android release", android.os.Build.VERSION.SDK_INT, info.sdk)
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
        val first = engine()
        try {
            assertTrue(first.runtimeInfo().uid >= 0)
        } finally {
            first.close()
        }

        val second = engine()
        try {
            assertTrue("A fresh client must bind after the previous client closed.", second.runtimeInfo().uid >= 0)
        } finally {
            second.close()
        }
    }

    @Test
    fun allowListedSettingsWriteIsVerifiedByReadBackWithoutChangingValue() = runBlocking {
        val engine = engine()
        try {
            val original = engine.readSetting("global", "animator_duration_scale")
            val numeric = original.toFloatOrNull()
            assumeTrue("Cannot safely preserve an unrecognised animation scale: $original",
                numeric != null && numeric in 0f..10f)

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
    fun wifiToggleRoundTripRestoresOriginalStateWhenExplicitlyEnabled() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Set instrumentation argument allowRadioToggle=true to permit temporary Wi-Fi changes.",
            args.getString("allowRadioToggle") == "true")
        val engine = engine()
        var original: String? = null
        try {
            original = engine.getWifiState()
            assumeTrue("Cannot safely restore an unknown initial Wi-Fi state.", original in setOf("ENABLED", "DISABLED"))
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
    fun bluetoothToggleRoundTripRestoresOriginalStateWhenExplicitlyEnabled() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Set instrumentation argument allowRadioToggle=true to permit temporary Bluetooth changes.",
            args.getString("allowRadioToggle") == "true")
        val engine = engine()
        var original: String? = null
        try {
            original = engine.getBluetoothState()
            assumeTrue("Cannot safely restore an unknown initial Bluetooth state.", original in setOf("ENABLED", "DISABLED"))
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
