package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionCapabilityRegistryTest {
    @Test fun registryCoversEveryBlockTypeExactlyOnce() {
        val results = ActionCapabilityRegistry.resolveAll(CapabilityEnvironment(apiLevel = 35))
        assertEquals(AutomationBlockType.entries.toSet(), results.map { it.blockType }.toSet())
        assertEquals(AutomationBlockType.entries.size, results.size)
    }

    @Test fun privilegedShellRequiresConnectedAndAuthorizedShizuku() {
        val disconnected = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHELL_COMMAND,
            CapabilityEnvironment(apiLevel = 35)
        )
        assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, disconnected.status)

        val connectedButNotAuthorized = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHELL_COMMAND,
            CapabilityEnvironment(apiLevel = 35, shizukuBinderAvailable = true)
        )
        assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, connectedButNotAuthorized.status)

        val authorized = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHELL_COMMAND,
            CapabilityEnvironment(apiLevel = 35, shizukuBinderAvailable = true, shizukuPermissionGranted = true)
        )
        assertEquals(CapabilityStatus.READY, authorized.status)
    }

    @Test fun unsupportedShizukuVersionIsDistinguishedFromDisconnectedService() {
        val result = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHELL_COMMAND,
            CapabilityEnvironment(apiLevel = 35, shizukuSupported = false)
        )
        assertEquals(CapabilityStatus.UNSUPPORTED_BY_ANDROID, result.status)
        assertTrue(result.reason.contains("too old"))
    }

    @Test fun restrictedAndroidOperationsAreNeverAdvertisedAsReady() {
        val environment = CapabilityEnvironment(apiLevel = 35)
        listOf(
            AutomationBlockType.SET_BLUETOOTH_STATE,
            AutomationBlockType.SET_AIRPLANE_MODE_STATE,
            AutomationBlockType.APP_KILL
        ).forEach { type ->
            assertEquals(CapabilityStatus.UNSUPPORTED_BY_ANDROID, ActionCapabilityRegistry.resolve(type, environment).status)
        }
    }

    @Test fun notificationPermissionIsRequiredOnlyOnAndroid13AndLater() {
        val denied = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHOW_NOTIFICATION,
            CapabilityEnvironment(apiLevel = 34)
        )
        assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, denied.status)

        val granted = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHOW_NOTIFICATION,
            CapabilityEnvironment(apiLevel = 34, notificationsPermissionGranted = true)
        )
        assertEquals(CapabilityStatus.READY, granted.status)

        val legacy = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SHOW_NOTIFICATION,
            CapabilityEnvironment(apiLevel = 32)
        )
        assertEquals(CapabilityStatus.READY, legacy.status)
    }

    @Test fun genericAccessibilityActionsRequireTheAccessibilityProvider() {
        val denied = ActionCapabilityRegistry.resolve(
            AutomationBlockType.ACTION,
            CapabilityEnvironment(apiLevel = 35)
        )
        assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, denied.status)

        val granted = ActionCapabilityRegistry.resolve(
            AutomationBlockType.ACTION,
            CapabilityEnvironment(apiLevel = 35, accessibilityServiceEnabled = true)
        )
        assertEquals(CapabilityStatus.READY, granted.status)
    }

    @Test fun nodeBasedUiActionsRequireTheAccessibilityProvider() {
        val types = listOf(
            AutomationBlockType.UI_TAP_NODE,
            AutomationBlockType.UI_SET_TEXT,
            AutomationBlockType.UI_SET_CHECKED,
            AutomationBlockType.UI_SCROLL,
            AutomationBlockType.UI_GLOBAL_ACTION
        )
        types.forEach { type ->
            assertEquals(
                CapabilityStatus.USER_PERMISSION_REQUIRED,
                ActionCapabilityRegistry.resolve(type, CapabilityEnvironment(apiLevel = 35)).status
            )
            assertEquals(
                CapabilityStatus.READY,
                ActionCapabilityRegistry.resolve(type, CapabilityEnvironment(apiLevel = 35, accessibilityServiceEnabled = true)).status
            )
        }
    }

    @Test fun specialSettingsPermissionIsExplicit() {
        val denied = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SET_SCREEN_BRIGHTNESS,
            CapabilityEnvironment(apiLevel = 35)
        )
        assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, denied.status)
        assertTrue(denied.requiredUserAction!!.contains("Modify system settings"))

        val granted = ActionCapabilityRegistry.resolve(
            AutomationBlockType.SET_SCREEN_BRIGHTNESS,
            CapabilityEnvironment(apiLevel = 35, writeSettingsGranted = true)
        )
        assertEquals(CapabilityStatus.READY, granted.status)
    }

    @Test fun motionSensorTriggersRespectTheOptInObservationGate() {
        val paused = CapabilityEnvironment(apiLevel = 35, observationEnabled = false)
        val enabled = CapabilityEnvironment(
            apiLevel = 35,
            observationEnabled = true,
            significantMotionSensorAvailable = true,
            pickupSensorsAvailable = true
        )
        listOf(
            AutomationBlockType.SIGNIFICANT_MOTION,
            AutomationBlockType.DEVICE_PICKUP
        ).forEach { type ->
            assertEquals(CapabilityStatus.USER_PERMISSION_REQUIRED, ActionCapabilityRegistry.resolve(type, paused).status)
            assertEquals(CapabilityStatus.READY, ActionCapabilityRegistry.resolve(type, enabled).status)
        }
    }

    @Test fun motionTriggersAreUnsupportedWhenRequiredHardwareIsAbsent() {
        val environment = CapabilityEnvironment(apiLevel = 35, observationEnabled = true)
        assertEquals(
            CapabilityStatus.UNSUPPORTED_BY_ANDROID,
            ActionCapabilityRegistry.resolve(AutomationBlockType.SIGNIFICANT_MOTION, environment).status
        )
        assertEquals(
            CapabilityStatus.UNSUPPORTED_BY_ANDROID,
            ActionCapabilityRegistry.resolve(AutomationBlockType.DEVICE_PICKUP, environment).status
        )
    }

    @Test fun unknownImportedBlocksRemainInert() {
        val result = ActionCapabilityRegistry.resolve(
            AutomationBlockType.OPAQUE_IMPORTED,
            CapabilityEnvironment(apiLevel = 35)
        )
        assertEquals(CapabilityStatus.IMPORT_ONLY, result.status)
        assertFalse(result.reason.isBlank())
    }
}
