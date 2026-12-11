package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode

/**
 * Turns high-confidence recurring signals into review-only workflow proposals.
 * Generated workflows only record local events; they never infer a consequential
 * action from an observation or execute without a separate runtime approval.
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
    val suggestedFlow: AutomationFlow
)

class HabitOpportunityEngine {
    private val supportedTriggers = setOf(
        "NETWORK_AVAILABLE", "NETWORK_LOST", "POWER_CONNECTED",
        "POWER_DISCONNECTED", "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE",
        "APP_FOREGROUND"
    )

    fun propose(
        habits: List<HabitHypothesis>,
        minimumConfidence: Double = DEFAULT_MINIMUM_CONFIDENCE
    ): List<HabitAutomationProposal> {
        require(minimumConfidence in 0.0..1.0)
        return habits.asSequence()
            .filter { it.eventType in supportedTriggers }
            .filter { it.sampleCount >= 3 && it.confidence >= minimumConfidence }
            .filter { it.eventType != "APP_FOREGROUND" || isPackageName(it.contextPackage) }
            .map { habit ->
                val title = when (habit.eventType) {
                    "NETWORK_AVAILABLE", "NETWORK_LOST" -> "Learn network routine"
                    "POWER_CONNECTED", "POWER_DISCONNECTED" -> "Learn charging routine"
                    "SCREEN_ON", "SCREEN_OFF" -> "Learn device-use rhythm"
                    "APP_FOREGROUND" -> "Learn app-opening routine"
                    else -> "Learn battery routine"
                }
                val triggerType = if (habit.eventType == "APP_FOREGROUND") {
                    AutomationBlockType.APP_FOREGROUND
                } else {
                    AutomationBlockType.TRIGGER
                }
                val triggerConfig = if (habit.eventType == "APP_FOREGROUND") {
                    mapOf("packageName" to habit.contextPackage)
                } else {
                    mapOf("eventType" to habit.eventType, "source" to habit.source)
                }
                val trigger = AutomationNode(
                    type = triggerType,
                    title = "Observed trigger: ${habit.eventType}",
                    config = triggerConfig
                )
                val log = AutomationNode(
                    type = AutomationBlockType.LOG_EVENT,
                    title = "Record another occurrence",
                    config = mapOf("message" to "Record recurring signal: ${habit.eventType}")
                )
                val end = AutomationNode(type = AutomationBlockType.END)
                val flow = AutomationFlow(
                    id = "proposal-${habit.id}",
                    name = title,
                    nodes = listOf(trigger, log, end),
                    connections = listOf(
                        AutomationConnection(trigger.id, "NEXT", log.id),
                        AutomationConnection(log.id, "NEXT", end.id)
                    ),
                    constraints = listOf(
                        "Automatically discovered from ${habit.sampleCount} local observations.",
                        "Purpose is a hypothesis and must be reviewed.",
                        "Generated action only records a local event; no device setting or external action is changed.",
                        "Not executable until the user reviews and separately approves its exact scope."
                    ),
                    sourceFormat = "MAINO_AUTONOMOUS_PROPOSAL_V1"
                )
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
                    suggestedFlow = flow
                )
            }
            .sortedWith(compareByDescending<HabitAutomationProposal> { it.confidence }.thenByDescending { it.sampleCount })
            .toList()
    }

    private fun isPackageName(value: String): Boolean {
        val parts = value.split('.')
        return parts.size >= 2 && parts.all { part ->
            part.isNotEmpty() && (part.first().isLetter() || part.first() == '_') &&
                part.drop(1).all { it.isLetterOrDigit() || it == '_' }
        }
    }

    companion object {
        const val DEFAULT_MINIMUM_CONFIDENCE = 0.55
    }
}
