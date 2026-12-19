package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.automation.AutomationNode

/**
 * Turns an observed pattern into a user-confirmed, inert learning draft.
 * Purpose and preferred timing are metadata only; they are not an executable
 * schedule or permission to perform device actions.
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

        val uiActions = opportunity.uiActions
        val trigger = if (uiActions.isNotEmpty()) {
            val packageName = uiActions.first().packageName
            require(uiActions.all { it.packageName == packageName }) {
                "A captured UI draft must target one application package."
            }
            AutomationNode(
                type = AutomationBlockType.APP_FOREGROUND,
                title = "Open target app",
                config = mapOf("packageName" to packageName)
            )
        } else {
            AutomationNode(
                type = AutomationBlockType.TRIGGER,
                title = "Observed trigger: " + opportunity.trigger,
                config = mapOf("event" to opportunity.trigger)
            )
        }

        val actionNodes = uiActions.mapIndexed { index, action ->
            val config = buildMap {
                put("packageName", action.packageName)
                put("resourceId", action.resourceId)
                action.className?.takeIf { it.isNotBlank() }?.let { put("className", it) }
                when (action.type) {
                    UiDraftActionType.TAP -> put("allowClickableAncestor", "true")
                    UiDraftActionType.SCROLL -> put("direction", action.direction ?: "DOWN")
                }
            }
            when (action.type) {
                UiDraftActionType.TAP -> AutomationNode(
                    type = AutomationBlockType.UI_TAP_NODE,
                    title = "Captured tap ${index + 1}",
                    config = config
                )
                UiDraftActionType.SCROLL -> AutomationNode(
                    type = AutomationBlockType.UI_SCROLL,
                    title = "Captured scroll ${index + 1}",
                    config = config
                )
            }
        }
        val logMessage = if (uiActions.isNotEmpty()) {
            "User-confirmed task: $safePurpose. Review captured UI targets; text-entry values were not recorded."
        } else {
            "User-confirmed task: $safePurpose"
        }
        val log = AutomationNode(
            type = AutomationBlockType.LOG_EVENT,
            title = "Record reviewed task",
            config = mapOf("message" to logMessage)
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val nodes = listOf(trigger) + actionNodes + listOf(log, end)
        val connections = nodes.zipWithNext().map { (from, to) ->
            AutomationConnection(from.id, "NEXT", to.id)
        }
        val constraints = buildList {
            add("USER_REVIEWED_LEARNING_DRAFT")
            add("PREFERRED_TIMING_IS_METADATA_ONLY")
            if (uiActions.isNotEmpty()) add("UI_ACTIONS_REQUIRE_ACCESSIBILITY_APPROVAL")
            if (opportunity.textEntryStepCount > 0) add("TEXT_ENTRY_VALUES_NOT_CAPTURED")
            add("REAL_WORLD_EXECUTION_DISABLED")
        }
        val flow = AutomationFlow(
            name = safePurpose,
            nodes = nodes,
            connections = connections,
            variables = mapOf(
                "userPurpose" to safePurpose,
                "preferredTiming" to safeTiming,
                "observedPattern" to opportunity.name,
                "observedEvidence" to opportunity.rationale,
                "heuristicConfidence" to opportunity.confidence.toString(),
                "observedUiActionCount" to uiActions.size.toString(),
                "observedTextEntrySteps" to opportunity.textEntryStepCount.toString()
            ),
            constraints = constraints,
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
