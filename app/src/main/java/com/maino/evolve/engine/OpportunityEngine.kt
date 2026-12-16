package com.maino.evolve.engine

data class AutomationOpportunity(
    val name: String,
    val trigger: String,
    val steps: List<String>,
    val rationale: String,
    val confidence: Double
)

/** Converts repeated local event sequences into safe, non-executing draft ideas. */
class OpportunityEngine {
    private val supportedTriggers = setOf(
        "NETWORK_AVAILABLE", "NETWORK_LOST", "POWER_CONNECTED", "POWER_DISCONNECTED",
        "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE", "APP_FOREGROUND", "APP_BACKGROUND"
    )

    fun suggest(patterns: List<PatternSequence>): List<AutomationOpportunity> =
        patterns.mapNotNull { pattern ->
            val trigger = if (pattern.firstEventType == "APP_FOREGROUND" && pattern.secondEventType == "APP_BACKGROUND") {
                "APP_FOREGROUND"
            } else pattern.secondEventType
            if (trigger !in supportedTriggers) return@mapNotNull null
            val check = when (trigger) {
                "NETWORK_AVAILABLE", "NETWORK_LOST" -> "CHECK_NETWORK"
                "BATTERY_STATE", "POWER_CONNECTED", "POWER_DISCONNECTED" -> "CHECK_BATTERY"
                "APP_FOREGROUND", "APP_BACKGROUND" -> "CHECK_APP_CONTEXT"
                else -> "CHECK"
            }
            AutomationOpportunity(
                name = "Study ${pattern.key}",
                trigger = trigger,
                steps = listOf("TRIGGER:$trigger", check, "RECORD_EVENT", "END"),
                rationale = "Observed ${pattern.key} ${pattern.occurrences} times. Save as a draft for review.",
                confidence = pattern.confidence
            )
        }
}
