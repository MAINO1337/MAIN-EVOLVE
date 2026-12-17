package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode

/**
 * Turns an observed pattern into a user-confirmed, inert learning draft.
 * Purpose and preferred timing are stored as metadata; they are not an
 * executable schedule or permission to perform device actions.
 */
object LearningReviewFlowFactory {
    fun create(
        opportunity: AutomationOpportunity,
        purpose: String,
        preferredTiming: String
    ): AutomationFlow {
        val safePurpose = purpose.trim().take(80)
        val safeTiming = preferredTiming.trim().take(120)
        require(safePurpose.isNotBlank()) { "A task purpose must be confirmed before saving." }
        require(safeTiming.isNotBlank()) { "A preferred trigger timing must be supplied." }

        val trigger = AutomationNode(
            type = AutomationBlockType.TRIGGER,
            title = "Observed trigger: " + opportunity.trigger,
            config = mapOf("event" to opportunity.trigger)
        )
        val log = AutomationNode(
            type = AutomationBlockType.LOG_EVENT,
            title = "Record reviewed task",
            config = mapOf("message" to "User-confirmed task: " + safePurpose)
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(
            name = safePurpose,
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection(trigger.id, "NEXT", log.id),
                AutomationConnection(log.id, "NEXT", end.id)
            ),
            variables = mapOf(
                "userPurpose" to safePurpose,
                "preferredTiming" to safeTiming,
                "observedPattern" to opportunity.name,
                "observedEvidence" to opportunity.rationale,
                "heuristicConfidence" to opportunity.confidence.toString()
            ),
            constraints = listOf(
                "USER_REVIEWED_LEARNING_DRAFT",
                "PREFERRED_TIMING_IS_METADATA_ONLY",
                "REAL_WORLD_EXECUTION_DISABLED"
            ),
            sourceFormat = "MAINO_LEARNING_REVIEW"
        )
        val validation = AutomationFlowValidator().validate(flow)
        require(validation.valid) {
            "Generated learning draft failed validation: " +
                validation.issues.joinToString("; ") { it.message }
        }
        return flow
    }
}
