package com.maino.evolve.observer

/**
 * Whitelists structural accessibility metadata. Text, descriptions, values and node
 * content are deliberately not accepted by this API.
 */
data class SanitizedAccessibilitySignal(
    val packageName: String,
    val eventType: String,
    val className: String,
    val viewId: String
)

object AccessibilitySignalSanitizer {
    fun sanitize(
        packageName: String,
        eventType: String,
        className: String,
        viewId: String,
        isPassword: Boolean
    ): SanitizedAccessibilitySignal? {
        if (isPassword) return null
        if (packageName.isBlank() || packageName.length > 180) return null
        if (eventType !in setOf("CLICK", "SCREEN")) return null
        if (className.contains("EditText", ignoreCase = true)) return null
        return SanitizedAccessibilitySignal(
            packageName = packageName.trim(),
            eventType = eventType,
            className = className.take(180),
            viewId = viewId.take(240)
        )
    }
}
