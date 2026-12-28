package com.maino.evolve.privileged

/** Shared policy for safe, bounded system-settings access from the privileged service. */
object DeviceControlPolicy {
    private val readable = setOf(
        "global:airplane_mode_on",
        "global:wifi_on",
        "global:window_animation_scale",
        "global:transition_animation_scale",
        "global:animator_duration_scale",
        "secure:location_mode",
        "system:screen_brightness",
        "system:screen_brightness_mode",
        "system:accelerometer_rotation",
        "system:user_rotation",
        "system:font_scale"
    )

    fun isReadableSetting(namespace: String, key: String): Boolean =
        "$namespace:$key" in readable

    fun isWritableSetting(namespace: String, key: String, value: String): Boolean {
        if (value.length !in 1..16 || value.any { !(it.isDigit() || it == '.' || it == '-') }) return false
        return when ("$namespace:$key") {
            "system:screen_brightness" -> value.toIntOrNull()?.let { it in 0..255 } == true
            "system:screen_brightness_mode" -> value in setOf("0", "1")
            "system:accelerometer_rotation" -> value in setOf("0", "1")
            "system:user_rotation" -> value in setOf("0", "1", "2", "3")
            "global:window_animation_scale",
            "global:transition_animation_scale",
            "global:animator_duration_scale" -> value.toFloatOrNull()?.let { it in 0f..10f } == true
            else -> false
        }
    }

    fun parseWifiState(text: String): String? {
        Regex("(?im)^\\s*mWifiEnabled\\s*[:=]\\s*(true|false)\\b")
            .find(text)?.groupValues?.get(1)?.let { return if (it.equals("true", true)) "ENABLED" else "DISABLED" }
        if (Regex("(?i)\\bwi-?fi\\b[^\\n]*\\b(?:disabled|off|not enabled)\\b").containsMatchIn(text)) return "DISABLED"
        if (Regex("(?i)\\bwi-?fi\\b[^\\n]*\\b(?:enabled|on)\\b").containsMatchIn(text)) return "ENABLED"
        return null
    }

    fun parseBluetoothState(text: String): String? {
        // dumpsys bluetooth_manager contains diagnostic/profile state lines as well
        // as the adapter's authoritative enabled flag. A stale profile mState=OFF
        // must not override "enabled: true" for the Bluetooth adapter itself.
        val enabled = Regex("(?im)^\\s*enabled\\s*[:=]\\s*(true|false)\\b")
            .findAll(text).lastOrNull()?.groupValues?.get(1)
        if (enabled != null) return if (enabled.equals("true", true)) "ENABLED" else "DISABLED"

        val adapterEnabled = Regex("(?im)^\\s*mEnabled\\s*[:=]\\s*(true|false)\\b")
            .findAll(text).lastOrNull()?.groupValues?.get(1)
        if (adapterEnabled != null) return if (adapterEnabled.equals("true", true)) "ENABLED" else "DISABLED"

        val bluetoothStatus = Regex("(?im)^\\s*Bluetooth is (enabled|disabled)\\s*$")
            .findAll(text).lastOrNull()?.groupValues?.get(1)
        if (bluetoothStatus != null) return if (bluetoothStatus.equals("enabled", true)) "ENABLED" else "DISABLED"

        val state = Regex("(?im)^\\s*(?:m)?state\\s*[:=]\\s*(ON|OFF)\\b")
            .findAll(text).lastOrNull()?.groupValues?.get(1)
        return when (state?.uppercase()) {
            "ON" -> "ENABLED"
            "OFF" -> "DISABLED"
            else -> null
        }
    }
}
