package com.maino.evolve.engine

/**
 * A bounded description of observable device activity. It deliberately does
 * not claim to know the user's goal, motivation, or intended next action.
 */
data class ActivityHypothesis(
    val sessionStartTimestamp: Long,
    val activityClass: String,
    val supportingEventCount: Int,
    val evidenceTypes: List<String>,
    val heuristicEvidenceScore: Double,
    val explanation: String,
    val userPurposeKnown: Boolean = false
)

/**
 * Maps repeated, distinct event types to conservative activity categories.
 * Scores are evidence heuristics, not calibrated probabilities.
 */
class ActivityInferenceEngine {
    private data class Rule(
        val activityClass: String,
        val requiredTypes: Set<String>,
        val explanation: String
    )

    private val rules = listOf(
        Rule(
            "SCREEN_INTERACTION",
            setOf("SCREEN_ON", "SCREEN_OFF"),
            "Both display-on and display-off signals occurred in this session."
        ),
        Rule(
            "NETWORK_TRANSITION",
            setOf("NETWORK_AVAILABLE", "NETWORK_LOST"),
            "Both network-available and network-lost signals occurred in this session."
        ),
        Rule(
            "POWER_STATE_TRANSITION",
            setOf("POWER_CONNECTED", "POWER_DISCONNECTED"),
            "Both external-power connection and disconnection signals occurred in this session."
        ),
        Rule(
            "APP_USAGE_SESSION",
            setOf("APP_FOREGROUND", "APP_BACKGROUND"),
            "A package-level app foreground session was observed with Usage Access; the user's purpose is not inferred."
        )
    )

    fun infer(sessions: List<TaskSession>): List<ActivityHypothesis> =
        sessions.flatMap { session ->
            val counts = session.events.groupingBy { it.type }.eachCount()
            val distinctTypes = counts.keys
            val ruleHypotheses = rules.mapNotNull { rule ->
                val evidenceTypes = rule.requiredTypes.filter { it in distinctTypes }.sorted()
                if (evidenceTypes.size < rule.requiredTypes.size) return@mapNotNull null

                val supportingCount = evidenceTypes.sumOf { counts[it] ?: 0 }
                val extraTypes = (distinctTypes - rule.requiredTypes).size
                val repeatedSignals = (supportingCount - rule.requiredTypes.size).coerceAtLeast(0)
                val score = (0.45 + extraTypes * 0.05 + repeatedSignals * 0.025)
                    .coerceAtMost(MAX_HEURISTIC_SCORE)

                ActivityHypothesis(
                    sessionStartTimestamp = session.startTimestamp,
                    activityClass = rule.activityClass,
                    supportingEventCount = supportingCount,
                    evidenceTypes = evidenceTypes,
                    heuristicEvidenceScore = score,
                    explanation = rule.explanation
                )
            }
            val uiEvents = session.events.filter { it.type in UI_CAPTURE_EVENT_TYPES }
            val uiHypothesis = if (uiEvents.size >= 2) {
                val score = (0.40 + (uiEvents.size - 2) * 0.03).coerceAtMost(MAX_HEURISTIC_SCORE)
                listOf(
                    ActivityHypothesis(
                        sessionStartTimestamp = session.startTimestamp,
                        activityClass = "UI_INTERACTION_SEQUENCE",
                        supportingEventCount = uiEvents.size,
                        evidenceTypes = uiEvents.map { it.type }.distinct().sorted(),
                        heuristicEvidenceScore = score,
                        explanation = "An explicitly enabled Automate This capture recorded UI interaction metadata. The app and task purpose are not inferred."
                    )
                )
            } else emptyList()
            ruleHypotheses + uiHypothesis
        }.sortedWith(
            compareBy<ActivityHypothesis> { it.sessionStartTimestamp }
                .thenByDescending { it.heuristicEvidenceScore }
                .thenBy { it.activityClass }
        )

    companion object {
        private val UI_CAPTURE_EVENT_TYPES = setOf(
            "UI_NODE_CLICKED", "UI_NODE_FOCUSED", "UI_NODE_SCROLLED",
            "UI_NODE_SELECTED", "UI_WINDOW_CHANGED"
        )
        const val MAX_HEURISTIC_SCORE = 0.85
    }
}
