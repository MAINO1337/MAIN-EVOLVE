package com.maino.evolve.engine

/** Metadata-only record of a user interaction during an explicit Automate This capture. */
data class UiCaptureMetadata(
    val eventType: String,
    val packageName: String,
    val viewId: String? = null,
    val className: String? = null,
    val clickable: Boolean? = null,
    val checkable: Boolean? = null,
    val editable: Boolean? = null,
    val scrollable: Boolean? = null,
    val enabled: Boolean? = null,
    val scrollDirection: String? = null
)

/**
 * Privacy policy for explicit UI task capture. It deliberately has no text,
 * content-description, key-event or notification fields.
 */
object AutomateThisUiCapturePolicy {
    private val sensitiveIdTerms = setOf("password", "passcode", "pin", "otp", "secret", "token", "credential")
    private val ignoredSystemPackages = setOf(
        "com.android.systemui",
        "com.android.permissioncontroller",
        "com.google.android.packageinstaller"
    )

    fun shouldIgnorePackage(packageName: String, ownPackage: String, defaultImePackage: String?): Boolean {
        if (packageName.isBlank() || packageName == ownPackage || packageName == defaultImePackage) return true
        if (packageName in ignoredSystemPackages) return true
        return packageName.contains("inputmethod", ignoreCase = true) ||
            packageName.contains("keyboard", ignoreCase = true)
    }

    fun isSensitiveNode(
        password: Boolean,
        accessibilityDataSensitive: Boolean,
        viewId: String?
    ): Boolean {
        if (password || accessibilityDataSensitive) return true
        val normalized = viewId.orEmpty().lowercase()
        return sensitiveIdTerms.any { it in normalized }
    }

    fun attributes(metadata: UiCaptureMetadata): String = buildList {
        add("packageName=" + safe(metadata.packageName))
        metadata.viewId?.takeIf { it.isNotBlank() }?.let { add("viewId=" + safe(it)) }
        metadata.className?.takeIf { it.isNotBlank() }?.let { add("className=" + safe(it)) }
        metadata.clickable?.let { add("clickable=$it") }
        metadata.checkable?.let { add("checkable=$it") }
        metadata.editable?.let { add("editable=$it") }
        metadata.scrollable?.let { add("scrollable=$it") }
        metadata.enabled?.let { add("enabled=$it") }
        metadata.scrollDirection?.let { add("direction=" + safe(it)) }
    }.joinToString(";").take(4_096)

    fun summary(metadata: UiCaptureMetadata): String {
        val action = when (metadata.eventType) {
            "UI_NODE_CLICKED" -> "UI element click"
            "UI_NODE_FOCUSED" -> "UI element focus"
            "UI_NODE_SCROLLED" -> "UI element scroll"
            "UI_NODE_SELECTED" -> "UI element selection"
            "UI_WINDOW_CHANGED" -> "app window change"
            else -> "UI interaction"
        }
        return "Observed $action in ${metadata.packageName}."
    }

    private fun safe(value: String): String = value
        .replace(';', '_')
        .replace('=', '_')
        .replace('\n', ' ')
        .replace('\r', ' ')
        .take(512)
}
