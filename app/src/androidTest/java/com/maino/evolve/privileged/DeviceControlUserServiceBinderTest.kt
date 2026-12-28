package com.maino.evolve.privileged

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maino.evolve.IDeviceControlService
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real UserService implementation through its generated AIDL Binder.
 * This validates the local Binder contract and safe service entry points; it does not
 * claim a Shizuku-manager cross-process or physical-device authorization test.
 */
@RunWith(AndroidJUnit4::class)
class DeviceControlUserServiceBinderTest {
    @Test
    fun userServiceExposesRuntimeDiagnosticsThroughAidlBinder() {
        val userService = DeviceControlUserService()
        val binder = userService.asBinder()
        assertNotNull(binder)

        val api = IDeviceControlService.Stub.asInterface(binder)
        val info = JSONObject(api.getRuntimeInfo())

        assertTrue(info.optInt("uid", -1) >= 0)
        assertTrue(info.optInt("sdk", -1) >= 29)
        assertTrue(info.optString("release").isNotBlank())
        assertTrue(info.optString("manufacturer").isNotBlank())
        assertTrue(info.optString("model").isNotBlank())
    }

    @Test
    fun binderRejectsSettingsOutsideExplicitReadAllowList() {
        val api = IDeviceControlService.Stub.asInterface(DeviceControlUserService().asBinder())

        assertEquals(
            "ERROR: setting is not on the read allow-list",
            api.readSetting("secure", "android_id")
        )
        assertEquals(
            "ERROR: setting is not on the read allow-list",
            api.readSetting("global", "device_provisioned")
        )
    }
}
