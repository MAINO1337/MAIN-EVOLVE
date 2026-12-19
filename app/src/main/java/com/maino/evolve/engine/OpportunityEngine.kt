package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class AutomationOpportunity(
    val name: String,
    val trigger: String,
    val steps: List<String>,
    val rationale: String,
    val confidence: Double
)

/** Converts repeated local event sequences into safe, non-executing draft ideas. */
class OpportunityEngine {
    // Keep suggestions aligned with events that WorkflowEventRouter can actually
    // deliver to a matching trigger. Generic network and background events are not
    // currently executable trigger types and must not be presented as runnable drafts.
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

    private fun mostObservedPackage(events: List<DeviceEvent>): String? =
        events.asSequence()
            .filter { it.type == "APP_FOREGROUND" }
            .mapNotNull { event ->
                event.attributes.split(';')
                    .firstOrNull { it.trim().startsWith("packageName=") || it.trim().startsWith("package=") }
                    ?.substringAfter('=')
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && it.length <= 255 }
            }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
}
