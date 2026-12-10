package com.maino.evolve.engine

/**
 * Turns high-confidence recurring signals into review-only opportunities.
 * It never guesses a consequential action: the only generated workflow records
 * the signal so that more context can be learned until the user defines an action.
 */
data class HabitAutomationProposal(
    val id: String,
    val title: String,
    val triggerEventType: String,
    val source: String,
    val sampleCount: Int,
    val confidence: Double,
    val recurrenceDescription: String,
    val estimatedNextOccurrence: Long,
    val purposeHypothesis: String,
    val evidenceDescription: String,
    val reviewOnlySteps: List<String>
)

class HabitOpportunityEngine {
    private val supportedTriggers = setOf(
        "NETWORK_AVAILABLE", "NETWORK_LOST", "POWER_CONNECTED",
        "POWER_DISCONNECTED", "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE"
    )

    fun propose(
        habits: List<HabitHypothesis>,
        minimumConfidence: Double = DEFAULT_MINIMUM_CONFIDENCE
    ): List<HabitAutomationProposal> {
        require(minimumConfidence in 0.0..1.0)
        return habits.asSequence()
            .filter { it.eventType in supportedTriggers }
            .filter { it.sampleCount >= 3 && it.confidence >= minimumConfidence }
            .map { habit ->
                val title = when (habit.eventType) {
                    "NETWORK_AVAILABLE", "NETWORK_LOST" -> "Learn network routine"
                    "POWER_CONNECTED", "POWER_DISCONNECTED" -> "Learn charging routine"
                    "SCREEN_ON", "SCREEN_OFF" -> "Learn device-use rhythm"
                    else -> "Learn battery routine"
                }
                HabitAutomationProposal(
                    id = habit.id,
                    title = title,
                    triggerEventType = habit.eventType,
                    source = habit.source,
                    sampleCount = habit.sampleCount,
                    confidence = habit.confidence,
                    recurrenceDescription = habit.recurrenceDescription,
                    estimatedNextOccurrence = habit.lastObservedAt + habit.medianIntervalMillis,
                    purposeHypothesis = habit.purposeHypothesis,
                    evidenceDescription = "${habit.sampleCount} observations from ${habit.source}; interval variation ${(habit.intervalVariation * 100).toInt()}%.",
                    reviewOnlySteps = listOf(
                        "TRIGGER:${habit.eventType}",
                        "CHECK",
                        "RECORD_EVENT",
                        "END"
                    )
                )
            }
            .sortedWith(compareByDescending<HabitAutomationProposal> { it.confidence }.thenByDescending { it.sampleCount })
            .toList()
    }

    companion object {
        const val DEFAULT_MINIMUM_CONFIDENCE = 0.55
    }
}
