package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

enum class UiDraftActionType { TAP, SCROLL }

data class UiActionDraft(
    val type: UiDraftActionType,
    val packageName: String,
    val resourceId: String,
    val className: String? = null,
    val direction: String? = null
)

data class AutomationOpportunity(
    val name: String,
    val trigger: String,
    val steps: List<String>,
    val rationale: String,
    val confidence: Double,
    val uiActions: List<UiActionDraft> = emptyList(),
    val textEntryStepCount: Int = 0
)

/** Converts repeated local event sequences into safe, non-executing draft ideas. */
class OpportunityEngine {
    // Keep suggestions aligned with events that WorkflowEventRouter can actually
    // deliver to a matching trigger. Generic network and background events are not
    // currently executable trigger types and must not be presented as runnable drafts.
    companion object {
        const val MAX_CAPTURED_UI_ACTIONS = 12
    }

    private val supportedTriggers = setOf(
        "WIFI_CONNECTED", "WIFI_DISCONNECTED", "POWER_CONNECTED",
        "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE", "APP_FOREGROUND"
    )

    fun suggest(patterns: List<PatternSequence>, events: List<DeviceEvent> = emptyList()): List<AutomationOpportunity> =
        patterns.mapNotNull { pattern ->
            val trigger = if (pattern.firstEventType == "APP_FOREGROUND" && pattern.secondEventType == "APP_BACKGROUND") {
                "APP_FOREGROUND"
            } else pattern.secondEventType
            if (trigger !in supportedTriggers ||
                !pattern.confidence.isFinite() || pattern.confidence !in 0.0..1.0
            ) return@mapNotNull null
            val check = when (trigger) {
                "WIFI_CONNECTED", "WIFI_DISCONNECTED" -> "CHECK_NETWORK"
                "BATTERY_STATE", "POWER_CONNECTED", "POWER_DISCONNECTED" -> "CHECK_BATTERY"
                "APP_FOREGROUND", "APP_BACKGROUND" -> "CHECK_APP_CONTEXT"
                else -> "CHECK"
            }
            val observedPackage = if (trigger == "APP_FOREGROUND") mostObservedPackage(events) else null
            AutomationOpportunity(
                name = observedPackage?.let { "Use app $it" } ?: "Study ${pattern.key}",
                trigger = trigger,
                steps = listOf("TRIGGER:$trigger", check, "RECORD_EVENT", "END"),
                rationale = if (observedPackage != null) {
                    "Most frequently observed foreground package: $observedPackage. The task purpose is not inferred; confirm it before saving."
                } else "Observed ${pattern.key} ${pattern.occurrences} times. Save as a draft for review.",
                confidence = pattern.confidence
            )
        }

    /**
     * Builds an editable candidate from one completed, explicitly started UI capture.
     * Only stable view IDs become executable draft steps. Text and keystrokes are never inferred.
     */
    fun suggestCapturedUiTask(captureEvents: List<DeviceEvent>): AutomationOpportunity? {
        fun attribute(event: DeviceEvent, key: String): String? =
            event.attributes.split(';').firstNotNullOfOrNull { raw ->
                val separator = raw.indexOf('=')
                if (separator <= 0 || !raw.substring(0, separator).trim().equals(key, ignoreCase = true)) {
                    null
                } else raw.substring(separator + 1).trim().takeIf { it.isNotBlank() }
            }

        val ordered = captureEvents.sortedWith(compareBy<DeviceEvent> { it.timestamp }.thenBy { it.id })
        val candidates = ordered.mapNotNull { event ->
            val packageName = attribute(event, "packageName") ?: return@mapNotNull null
            if (!isValidPackageName(packageName)) return@mapNotNull null
            val resourceId = attribute(event, "viewId") ?: return@mapNotNull null
            val className = attribute(event, "className")
            when (event.type) {
                "UI_NODE_CLICKED" -> UiActionDraft(UiDraftActionType.TAP, packageName, resourceId, className)
                "UI_NODE_SCROLLED" -> {
                    val direction = attribute(event, "direction")?.uppercase()
                    if (direction !in setOf("UP", "DOWN", "LEFT", "RIGHT")) null
                    else UiActionDraft(UiDraftActionType.SCROLL, packageName, resourceId, className, direction)
                }
                else -> null
            }
        }
        val selectedPackage = candidates.groupBy { it.packageName }
            .maxByOrNull { it.value.size } ?: return null
        if (selectedPackage.value.size < 2) return null
        val actions = selectedPackage.value.take(MAX_CAPTURED_UI_ACTIONS)
        val textEntryCount = ordered.count { event ->
            event.type == "UI_NODE_FOCUSED" &&
                attribute(event, "packageName") == selectedPackage.key &&
                attribute(event, "editable") == "true"
        }
        val taps = actions.count { it.type == UiDraftActionType.TAP }
        val scrolls = actions.count { it.type == UiDraftActionType.SCROLL }
        val steps = listOf("TRIGGER:APP_FOREGROUND") + actions.map { action ->
            when (action.type) {
                UiDraftActionType.TAP -> "UI_TAP_NODE:${action.resourceId}"
                UiDraftActionType.SCROLL -> "UI_SCROLL:${action.resourceId}:${action.direction}"
            }
        } + "END"
        return AutomationOpportunity(
            name = "Review UI sequence in ${selectedPackage.key}",
            trigger = "APP_FOREGROUND",
            steps = steps,
            rationale = "Explicit capture observed $taps taps and $scrolls scrolls in ${selectedPackage.key}. Text values were not recorded and task purpose is not inferred; review every target before approval.",
            confidence = (0.45 + (actions.size - 2) * 0.04).coerceAtMost(0.8),
            uiActions = actions,
            textEntryStepCount = textEntryCount
        )
    }

    private fun isValidPackageName(value: String): Boolean {
        if (value.isBlank() || value.length > 255 || value.any { it.isWhitespace() }) return false
        val segments = value.split('.')
        return segments.size >= 2 && segments.all { segment ->
            segment.isNotEmpty() && segment.first().isLetter() &&
                segment.drop(1).all { it.isLetterOrDigit() || it == '_' }
        }
    }

    private fun mostObservedPackage(events: List<DeviceEvent>): String? =
        events.asSequence()
            .filter { it.type == "APP_FOREGROUND" }
            .mapNotNull { event ->
                event.attributes.split(';')
                    .firstOrNull {
                        val key = it.substringBefore('=', "").trim()
                        key.equals("packageName", ignoreCase = true) ||
                            key.equals("package", ignoreCase = true)
                    }
                    ?.substringAfter('=')
                    ?.trim()
                    ?.takeIf(::isValidPackageName)
            }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()
            ?.key
}
