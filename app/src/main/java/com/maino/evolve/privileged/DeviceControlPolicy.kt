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
        if (Regex("(?im)^.*(?:Bluetooth is disabled|enabled\\s*[:=]\\s*false|mEnabled\\s*[:=]\\s*false|state\\s*[:=]\\s*OFF).*$").containsMatchIn(text)) return "DISABLED"
        if (Regex("(?im)^.*(?:Bluetooth is enabled|enabled\\s*[:=]\\s*true|mEnabled\\s*[:=]\\s*true|state\\s*[:=]\\s*ON).*$").containsMatchIn(text)) return "ENABLED"
        return null
    }
}
