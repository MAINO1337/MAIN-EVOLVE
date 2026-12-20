package com.maino.evolve.learning.data

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.data.LearningProposalEntity
import org.json.JSONObject
import java.util.UUID

/**
 * Converts an explicitly approved learning proposal into an editable flow draft.
 *
 * Observed UI interactions and notification actions become LOG_EVENT blocks;
 * they are evidence, not permission to replay taps or interact with other apps.
 * No flow produced here is enabled or executed.
 */
object ApprovedProposalFlowFactory {
    fun create(proposal: LearningProposalEntity): AutomationFlow {
        require(proposal.status == "APPROVED") {
            "Only an explicitly approved proposal can become a workflow draft."
        }
        require(proposal.id.isNotBlank()) { "Proposal ID cannot be blank." }
        val root = JSONObject(proposal.proposalJson)
        require(root.optInt("schemaVersion", -1) == 1) {
            "Unsupported learning proposal schema."
        }
        val triggerJson = root.optJSONObject("trigger")
            ?: throw IllegalArgumentException("Approved proposal has no trigger.")
        val triggerKind = triggerJson.optString("kind", "MANUAL")
        val triggerParameters = triggerJson.optJSONObject("parameters") ?: JSONObject()
        val timeTriggerConfig = if (triggerKind == "TIME_OF_DAY") {
            val hour = triggerParameters.optString("startHour").toIntOrNull()
                ?.takeIf { it in 0..23 }
                ?: throw IllegalArgumentException("Time-of-day proposal requires a valid startHour.")
            val dayTokens = triggerParameters.optString("daysOfWeek")
                .split(",").map(String::trim)
            val parsedDays = dayTokens.map { token ->
                token.toIntOrNull()
                    ?: throw IllegalArgumentException("Time-of-day proposal contains a malformed weekday.")
            }
            require(parsedDays.isNotEmpty() && parsedDays.all { it in 1..7 } &&
                parsedDays.distinct().size == parsedDays.size
            ) {
                "Time-of-day proposal requires unique ISO weekday numbers (1–7)."
            }
            val dayNumbers = parsedDays.toSet()
            val dayNames = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
            mapOf(
                "time" to "${hour.toString().padStart(2, '0')}:00",
                "repeat" to if (dayNumbers.size == 7) "DAILY" else "CUSTOM",
                "days" to dayNumbers.sorted().joinToString(",") { dayNames[it - 1] }
            )
        } else emptyMap()
        val triggerType = when (triggerKind) {
            "TIME_OF_DAY" -> AutomationBlockType.TIME_OF_DAY
            "APP_TRANSITION" -> AutomationBlockType.APP_FOREGROUND
            "NOTIFICATION" -> AutomationBlockType.NOTIFICATION_RECEIVED
            else -> AutomationBlockType.TRIGGER
        }

        val actionsJson = root.optJSONArray("actions")
            ?: throw IllegalArgumentException("Approved proposal has no action list.")
        require(actionsJson.length() <= MAX_ACTIONS) { "Proposal exceeds the draft action limit." }

        val nodes = mutableListOf<AutomationNode>()
        nodes += AutomationNode(
            id = nodeId(proposal.id, 0),
            type = triggerType,
            title = triggerJson.optString("description", triggerType.displayName).take(120),
            config = buildMap {
                put("source", "approved_learning_proposal")
                put("proposalId", proposal.id)
                put("observedTriggerKind", triggerKind)
                val parameters = triggerParameters
                parameters.keys().forEach { key ->
                    val configKey = when {
                        triggerType == AutomationBlockType.APP_FOREGROUND && key == "package" -> "packageName"
                        triggerType == AutomationBlockType.TIME_OF_DAY -> key
                        else -> "trigger.$key"
                    }
                    put(configKey, parameters.optString(key).take(128))
                }
                putAll(timeTriggerConfig)
            }
        )

        for (index in 0 until actionsJson.length()) {
            val action = actionsJson.optJSONObject(index)
                ?: throw IllegalArgumentException("Proposal action $index is malformed.")
            val observedType = action.optString("type", "Unknown")
            // Only app-launch intent is represented as an app action. Clicks,
            // notification actions and unknown side effects remain inert log blocks.
            val blockType = if (observedType == "StartActivity") {
                AutomationBlockType.OPEN_APP
            } else {
                AutomationBlockType.LOG_EVENT
            }
            nodes += AutomationNode(
                id = nodeId(proposal.id, index + 1),
                type = blockType,
                title = action.optString("description", observedType).take(120),
                config = buildMap {
                    put("source", "approved_learning_proposal")
                    put("proposalId", proposal.id)
                    put("observedActionType", observedType)
                    put("risk", action.optString("risk", "HIGH"))
                    val parameters = action.optJSONObject("parameters") ?: JSONObject()
                    parameters.keys().forEach { key ->
                        val configKey = if (blockType == AutomationBlockType.OPEN_APP && key == "package") {
                            "packageName"
                        } else if (blockType == AutomationBlockType.OPEN_APP) {
                            key
                        } else {
                            "observed.$key"
                        }
                        put(configKey, parameters.optString(key).take(128))
                    }
                }
            )
        }

        nodes += AutomationNode(
            id = nodeId(proposal.id, nodes.size),
            type = AutomationBlockType.END,
            title = "End — review before enabling"
        )
        val connections = nodes.zipWithNext().map { (from, to) ->
            AutomationConnection(fromNodeId = from.id, toNodeId = to.id)
        }
        return AutomationFlow(
            id = flowId(proposal.id),
            name = ("Learned: " + proposal.title).take(80),
            nodes = nodes,
            connections = connections,
            constraints = listOf(
                "GENERATED_FROM_APPROVED_LEARNING_PROPOSAL",
                "DRAFT_ONLY_NOT_ENABLED",
                "REQUIRES_USER_REVIEW_AND_EDIT",
                "NO_AUTOMATIC_EXECUTION",
                "OBSERVED_UI_AND_NOTIFICATION_ACTIONS_ARE_NOT_REPLAYED"
            ),
            sourceFormat = "LEARNING_PROPOSAL_DRAFT",
            sourceVersion = "1"
        )
    }

    fun flowId(proposalId: String): String =
        UUID.nameUUIDFromBytes("maino-evolve-approved-proposal-flow:$proposalId".toByteArray(Charsets.UTF_8)).toString()

    private fun nodeId(proposalId: String, index: Int): String =
        UUID.nameUUIDFromBytes("maino-evolve-approved-proposal-node:$proposalId:$index".toByteArray(Charsets.UTF_8)).toString()

    private const val MAX_ACTIONS = 248
}
