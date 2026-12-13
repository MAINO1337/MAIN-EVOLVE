package com.maino.evolve.optimizer

enum class OptimizationId {
    BATTERY_USAGE_REVIEW, BACKGROUND_ACTIVITY_REVIEW, STORAGE_PRESSURE_REVIEW,
    DISPLAY_POWER_REVIEW, NETWORK_USAGE_REVIEW, APP_CACHE_REVIEW, SCREEN_TIMEOUT
}

data class OptimizationPreference(
    val id: OptimizationId,
    val enabled: Boolean = true,
    val automatic: Boolean = false
)

data class DeviceHealthSnapshot(
    val batteryPercent: Int?,
    val storageFreeBytes: Long?,
    val storageTotalBytes: Long?,
    val isPowerSaveMode: Boolean,
    val isCharging: Boolean,
    val screenTimeoutMillis: Int? = null
) {
    init {
        require(batteryPercent == null || batteryPercent in 0..100)
        require(storageFreeBytes == null || storageFreeBytes >= 0)
        require(storageTotalBytes == null || storageTotalBytes >= 0)
        require(screenTimeoutMillis == null || screenTimeoutMillis >= 0)
    }
}

data class OptimizationRecommendation(
    val id: OptimizationId,
    val title: String,
    val reason: String,
    val priority: Int,
    val settingsAction: String,
    val automaticSafe: Boolean = false
)

/**
 * Produces actionable, reversible recommendations. Android/OEM-protected settings are opened
 * for the user; this engine never claims it can silently change settings it cannot control.
 */
class PhoneOptimizerEngine {
    fun analyse(
        snapshot: DeviceHealthSnapshot,
        preferences: List<OptimizationPreference>
    ): List<OptimizationRecommendation> {
        val enabled = preferences.filter { it.enabled }.associateBy { it.id }
        val result = mutableListOf<OptimizationRecommendation>()

        if (OptimizationId.STORAGE_PRESSURE_REVIEW in enabled && snapshot.storageFreeBytes != null &&
            snapshot.storageTotalBytes != null && snapshot.storageTotalBytes > 0
        ) {
            val freeRatio = snapshot.storageFreeBytes.toDouble() / snapshot.storageTotalBytes
            if (freeRatio < 0.15) result += recommendation(
                OptimizationId.STORAGE_PRESSURE_REVIEW, "Review storage pressure",
                "Less than 15% of device storage is free.", 1,
                "android.settings.INTERNAL_STORAGE_SETTINGS"
            )
        }
        if (OptimizationId.BATTERY_USAGE_REVIEW in enabled &&
            snapshot.batteryPercent != null && snapshot.batteryPercent <= 20 && !snapshot.isCharging
        ) {
            result += recommendation(
                OptimizationId.BATTERY_USAGE_REVIEW, "Review battery usage",
                "Battery is at or below 20% and the device is not charging.", 1,
                "android.settings.BATTERY_SAVER_SETTINGS"
            )
        }
        if (OptimizationId.BACKGROUND_ACTIVITY_REVIEW in enabled) {
            result += recommendation(
                OptimizationId.BACKGROUND_ACTIVITY_REVIEW, "Review background activity",
                "Check apps with unusually high background activity before restricting them.", 3,
                "android.settings.APPLICATION_SETTINGS"
            )
        }
        if (OptimizationId.DISPLAY_POWER_REVIEW in enabled) {
            result += recommendation(
                OptimizationId.DISPLAY_POWER_REVIEW, "Review display power",
                "Review brightness, screen timeout and refresh-rate settings.", 4,
                "android.settings.DISPLAY_SETTINGS"
            )
        }
        if (OptimizationId.NETWORK_USAGE_REVIEW in enabled) {
            result += recommendation(
                OptimizationId.NETWORK_USAGE_REVIEW, "Review network usage",
                "Inspect background data use and connectivity settings.", 4,
                "android.settings.DATA_USAGE_SETTINGS"
            )
        }
        if (OptimizationId.SCREEN_TIMEOUT in enabled && snapshot.screenTimeoutMillis != null &&
            snapshot.screenTimeoutMillis > ScreenTimeoutController.DEFAULT_TIMEOUT_MILLIS
        ) {
            result += recommendation(
                OptimizationId.SCREEN_TIMEOUT, "Reduce screen-on idle time",
                "Screen timeout is longer than the 60-second baseline.", 4,
                "android.settings.DISPLAY_SETTINGS"
            )
        }
        if (OptimizationId.APP_CACHE_REVIEW in enabled) {
            result += recommendation(
                OptimizationId.APP_CACHE_REVIEW, "Review app cache",
                "Inspect large app storage entries; clearing app data is never automated.", 5,
                "android.settings.MANAGE_APPLICATIONS_SETTINGS"
            )
        }
        return result.sortedBy { it.priority }
    }

    private fun recommendation(
        id: OptimizationId, title: String, reason: String, priority: Int, action: String
    ) = OptimizationRecommendation(id, title, reason, priority, action)
}
