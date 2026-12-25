package com.maino.evolve.terminal

import com.maino.evolve.privileged.DeviceControlPolicy

import org.junit.Assert.*
import org.junit.Test

class DeviceControlPolicyTest {
    @Test fun permitsOnlyExplicitlyListedReadSettings() {
        assertTrue(DeviceControlPolicy.isReadableSetting("global", "airplane_mode_on"))
        assertTrue(DeviceControlPolicy.isReadableSetting("system", "screen_brightness"))
        assertFalse(DeviceControlPolicy.isReadableSetting("secure", "android_id"))
        assertFalse(DeviceControlPolicy.isReadableSetting("global", "device_provisioned"))
    }

    @Test fun acceptsBoundedWriteValuesOnly() {
        assertTrue(DeviceControlPolicy.isWritableSetting("system", "screen_brightness", "180"))
        assertTrue(DeviceControlPolicy.isWritableSetting("system", "user_rotation", "3"))
        assertTrue(DeviceControlPolicy.isWritableSetting("global", "animator_duration_scale", "0.5"))
        assertFalse(DeviceControlPolicy.isWritableSetting("system", "screen_brightness", "999"))
        assertFalse(DeviceControlPolicy.isWritableSetting("system", "user_rotation", "4"))
        assertFalse(DeviceControlPolicy.isWritableSetting("global", "airplane_mode_on", "1"))
        assertFalse(DeviceControlPolicy.isWritableSetting("system", "screen_brightness", "1;reboot"))
    }

    @Test fun parsesWifiStateAndDoesNotGuessUnknownOutput() {
        assertEquals("ENABLED", DeviceControlPolicy.parseWifiState("Wi-Fi is enabled"))
        assertEquals("DISABLED", DeviceControlPolicy.parseWifiState("Wi-Fi is disabled"))
        assertEquals("ENABLED", DeviceControlPolicy.parseWifiState("mWifiEnabled: true"))
        assertEquals("DISABLED", DeviceControlPolicy.parseWifiState("Wi-Fi is not enabled"))
        assertEquals("DISABLED", DeviceControlPolicy.parseWifiState("Wi-Fi is enabled\nmWifiEnabled: false"))
        assertNull(DeviceControlPolicy.parseWifiState("permission denied"))
    }

    @Test fun parsesBluetoothStateAndDoesNotGuessUnknownOutput() {
        assertEquals("ENABLED", DeviceControlPolicy.parseBluetoothState("enabled: true"))
        assertEquals("DISABLED", DeviceControlPolicy.parseBluetoothState("enabled: false"))
        assertNull(DeviceControlPolicy.parseBluetoothState("Bluetooth service unavailable"))
    }
}
