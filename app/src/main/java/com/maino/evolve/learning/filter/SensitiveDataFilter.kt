package com.maino.evolve.learning.filter

import com.maino.evolve.learning.domain.model.ActivityEvent

/**
 * Conservative pre-persistence filter. Unknown metadata is discarded rather than stored.
 * A null view ID never short-circuits the free-text and package checks.
 */
object SensitiveDataFilter {
    private val blockedPackages = setOf("com.android.systemui")
    private val blockedPackageHints = listOf(
        "bank", "wallet", "payment", "paypal", "password", "authenticator"
    )
    private val sensitiveViewHints = listOf(
        "password", "passwd", "pin", "cvv", "card", "otp",
        "secret", "token", "credential", "auth"
    )
    private val allowedExtraKeys = setOf(
        "transport", "validated", "battery_percent", "plugged", "signal_type", "percent", "wifi",
        "screen_state", "view_role", "action_kind"
    )

    fun sanitise(event: ActivityEvent): ActivityEvent? {
        val packageName = event.packageName?.lowercase()
        if (packageName in blockedPackages) return null
        if (packageName != null && blockedPackageHints.any(packageName::contains)) return null

        val viewId = event.viewIdResourceName.orEmpty().lowercase()
        if (sensitiveViewHints.any(viewId::contains)) return null
        if (event.className?.contains("EditText", ignoreCase = true) == true) return null

        // Accessibility text, notification content and arbitrary payloads are never retained.
        val safeExtras = event.extras
            .filterKeys { it.lowercase() in allowedExtraKeys }
            .mapValues { (_, value) -> value.take(64) }

        return event.copy(
            className = event.className?.take(160),
            viewIdResourceName = event.viewIdResourceName?.take(160),
            notificationKey = null,
            actionId = event.actionId?.takeIf { it.length <= 64 },
            latitude = null,
            longitude = null,
            accuracyMeters = null,
            extras = safeExtras
        )
    }
}
