package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType

/**
 * Runtime capability inventory for the current Android device.
 *
 * This is deliberately descriptive: it never grants permissions or bypasses
 * Android policy. UI and execution admission can consume the same result so
 * unsupported actions are visible before a workflow is approved.
 */
enum class CapabilityStatus {
    READY,
    USER_PERMISSION_REQUIRED,
    SYSTEM_UI_FALLBACK,
    UNSUPPORTED_BY_ANDROID,
    SIMULATION_ONLY,
    IMPORT_ONLY
}

data class CapabilityEnvironment(
    val apiLevel: Int,
    val observationEnabled: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val notificationListenerGranted: Boolean = false,
    val notificationsPermissionGranted: Boolean = false,
    val accessibilityServiceEnabled: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val shizukuSupported: Boolean = true,
    val shizukuBinderAvailable: Boolean = false,
    val shizukuPermissionGranted: Boolean = false,
    val significantMotionSensorAvailable: Boolean = false,
    val pickupSensorsAvailable: Boolean = false
)

data class ActionCapability(
    val blockType: AutomationBlockType,
    val status: CapabilityStatus,
    val reason: String,
    val requiredUserAction: String? = null
)

object ActionCapabilityRegistry {
    fun resolve(type: AutomationBlockType, environment: CapabilityEnvironment): ActionCapability {
        fun result(
            status: CapabilityStatus,
            reason: String,
            action: String? = null
        ) = ActionCapability(type, status, reason, action)

        return when (type) {
            AutomationBlockType.TRIGGER,
            AutomationBlockType.WIFI_CONNECTED,
            AutomationBlockType.WIFI_DISCONNECTED,
            AutomationBlockType.NETWORK_AVAILABLE,
            AutomationBlockType.NETWORK_LOST,
            AutomationBlockType.NETWORK_VALIDATED,
            AutomationBlockType.NETWORK_UNVALIDATED,
            AutomationBlockType.BATTERY_CHANGED,
            AutomationBlockType.POWER_CONNECTED,
            AutomationBlockType.POWER_DISCONNECTED,
            AutomationBlockType.SCREEN_STATE,
            AutomationBlockType.TIME_OF_DAY ->
                result(CapabilityStatus.READY, "Time-of-day triggers are scheduled by the local event engine.")

            AutomationBlockType.SIGNIFICANT_MOTION ->
                when {
                    !environment.observationEnabled ->
                        result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Background observation is paused.", "Enable device observation.")
                    !environment.significantMotionSensorAvailable ->
                        result(CapabilityStatus.UNSUPPORTED_BY_ANDROID, "This device does not expose the hardware significant-motion sensor.")
                    else -> result(CapabilityStatus.READY, "The hardware significant-motion sensor is available.")
                }

            AutomationBlockType.DEVICE_PICKUP ->
                when {
                    !environment.observationEnabled ->
                        result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Background observation is paused.", "Enable device observation.")
                    !environment.pickupSensorsAvailable ->
                        result(CapabilityStatus.UNSUPPORTED_BY_ANDROID, "Device pickup detection requires both proximity and accelerometer sensors.")
                    else -> result(CapabilityStatus.READY, "Proximity and accelerometer sensors are available for pickup detection.")
                }

            AutomationBlockType.TRIGGER,
            AutomationBlockType.WIFI_CONNECTED,
            AutomationBlockType.WIFI_DISCONNECTED,
            AutomationBlockType.NETWORK_AVAILABLE,
            AutomationBlockType.NETWORK_LOST,
            AutomationBlockType.NETWORK_VALIDATED,
            AutomationBlockType.NETWORK_UNVALIDATED,
            AutomationBlockType.BATTERY_CHANGED,
            AutomationBlockType.POWER_CONNECTED,
            AutomationBlockType.POWER_DISCONNECTED,
            AutomationBlockType.SCREEN_STATE ->
                if (environment.observationEnabled) {
                    result(CapabilityStatus.READY, "Trigger can be observed by the local event engine.")
                } else {
                    result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Background observation is paused.", "Enable device observation.")
                }

            AutomationBlockType.APP_FOREGROUND ->
                if (environment.usageAccessGranted) result(CapabilityStatus.READY, "Foreground app events can be observed.")
                else result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Android protects app-usage history.", "Grant Usage Access in Android Settings.")

            AutomationBlockType.NOTIFICATION_RECEIVED ->
                if (environment.notificationListenerGranted) result(CapabilityStatus.READY, "Notification metadata access is enabled.")
                else result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Android requires explicit notification-listener access.", "Enable MAINO EVOLVE in Notification access settings.")

            AutomationBlockType.CONDITION,
            AutomationBlockType.CHECK_NETWORK,
            AutomationBlockType.CHECK_BATTERY,
            AutomationBlockType.CHECK_CHARGING,
            AutomationBlockType.CHECK_WIFI_SSID,
            AutomationBlockType.CHECK_TIME_RANGE,
            AutomationBlockType.BRANCH,
            AutomationBlockType.LOOP,
            AutomationBlockType.FOR_EACH,
            AutomationBlockType.SUBROUTINE,
            AutomationBlockType.FORK,
            AutomationBlockType.FIBER_STOP,
            AutomationBlockType.DELAY_UNTIL,
            AutomationBlockType.LABEL,
            AutomationBlockType.END,
            AutomationBlockType.WAIT,
            AutomationBlockType.SET_VARIABLE,
            AutomationBlockType.ARRAY_ADD,
            AutomationBlockType.ARRAY_REMOVE,
            AutomationBlockType.ARRAY_SET,
            AutomationBlockType.DICTIONARY_PUT,
            AutomationBlockType.DICTIONARY_REMOVE ->
                result(CapabilityStatus.SIMULATION_ONLY, "This block is interpreted by the workflow engine; it is not a standalone Android device action.")

            AutomationBlockType.LOG_EVENT,
            AutomationBlockType.SHOW_TOAST,
            AutomationBlockType.OPEN_APP,
            AutomationBlockType.OPEN_URL,
            AutomationBlockType.DIAL_NUMBER,
            AutomationBlockType.SHARE_TEXT,
            AutomationBlockType.SET_VOLUME,
            AutomationBlockType.VIBRATE,

            AutomationBlockType.SHOW_NOTIFICATION ->
                if (environment.apiLevel >= 33 && !environment.notificationsPermissionGranted) {
                    result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Android 13+ requires notification permission before app notifications can be shown.", "Grant MAINO EVOLVE notification permission.")
                } else {
                    result(CapabilityStatus.READY, "Notification permission is available.")
                }

            AutomationBlockType.SET_SCREEN_BRIGHTNESS ->
                if (environment.writeSettingsGranted) result(CapabilityStatus.READY, "Modify-system-settings access is available.")
                else result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Android requires special Modify system settings access.", "Grant Modify system settings in Android Settings.")

            AutomationBlockType.SET_WIFI_STATE ->
                result(CapabilityStatus.SYSTEM_UI_FALLBACK, "Android restricts direct Wi-Fi toggling for ordinary apps.", "Use the system connectivity panel.")

            AutomationBlockType.SET_BLUETOOTH_STATE,
            AutomationBlockType.SET_AIRPLANE_MODE_STATE,
            AutomationBlockType.APP_KILL ->
                result(CapabilityStatus.UNSUPPORTED_BY_ANDROID, "This operation is restricted to ordinary third-party apps on supported Android versions.")

            AutomationBlockType.SHELL_COMMAND ->
                when {
                    !environment.shizukuSupported -> result(CapabilityStatus.UNSUPPORTED_BY_ANDROID, "The installed Shizuku service version is too old for this integration.", "Update Shizuku or use a supported Sui/Shizuku version.")
                    !environment.shizukuBinderAvailable -> result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Shizuku service is not connected.", "Start Shizuku or Sui.")
                    !environment.shizukuPermissionGranted -> result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Shizuku has not authorized MAINO EVOLVE.", "Grant Shizuku permission.")
                    else -> result(CapabilityStatus.READY, "Shizuku is connected and has authorized this app; command policy still applies.")
                }

            AutomationBlockType.HTTP_REQUEST ->
                result(CapabilityStatus.SIMULATION_ONLY, "Network action execution is not yet admitted by the live dispatcher.")

            AutomationBlockType.UI_TAP_NODE,
            AutomationBlockType.UI_SET_TEXT,
            AutomationBlockType.UI_SET_CHECKED,
            AutomationBlockType.UI_SCROLL,
            AutomationBlockType.UI_GLOBAL_ACTION ->
                if (environment.accessibilityServiceEnabled) {
                    result(CapabilityStatus.READY, "The user-enabled Accessibility node driver is connected; selectors are resolved against the foreground app only.")
                } else {
                    result(CapabilityStatus.USER_PERMISSION_REQUIRED, "UI automation requires explicit Accessibility service enablement.", "Enable MAINO EVOLVE in Android Accessibility settings.")
                }

            AutomationBlockType.ACTION ->
                if (environment.accessibilityServiceEnabled) {
                    result(CapabilityStatus.READY, "The user-enabled Accessibility provider is available; the action name and arguments are still validated at dispatch.")
                } else {
                    result(CapabilityStatus.USER_PERMISSION_REQUIRED, "Generic tap/back/home actions require the user-enabled Accessibility service.", "Enable MAINO EVOLVE in Android Accessibility settings.")
                }

            AutomationBlockType.OPAQUE_IMPORTED ->
                result(CapabilityStatus.IMPORT_ONLY, "Unknown imported block data is preserved but cannot be executed.")
        }
    }

    fun resolveAll(environment: CapabilityEnvironment): List<ActionCapability> =
        AutomationBlockType.entries.map { resolve(it, environment) }
}
