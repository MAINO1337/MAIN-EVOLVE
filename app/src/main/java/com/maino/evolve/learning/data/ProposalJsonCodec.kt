package com.maino.evolve.learning.data

import com.maino.evolve.learning.domain.model.AutomationProposal
import org.json.JSONArray
import org.json.JSONObject

/** Small Android-platform JSON codec; no extra serialization dependency is required. */
object ProposalJsonCodec {
    fun encode(proposal: AutomationProposal): String {
        val trigger = JSONObject()
            .put("kind", proposal.trigger.kind.name)
            .put("description", proposal.trigger.description)
            .put("parameters", JSONObject(proposal.trigger.parameters))
        val conditions = JSONArray().apply {
            proposal.conditions.forEach { condition ->
                put(JSONObject().put("description", condition.description).put("expression", condition.expression))
            }
        }
        val actions = JSONArray().apply {
            proposal.actions.forEach { action ->
                put(
                    JSONObject()
                        .put("type", action.type)
                        .put("description", action.description)
                        .put("parameters", JSONObject(action.parameters))
                        .put("risk", action.risk.name)
                )
            }
        }
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("id", proposal.id)
            .put("patternId", proposal.patternId)
            .put("title", proposal.title)
            .put("explanation", proposal.explanation)
            .put("trigger", trigger)
            .put("conditions", conditions)
            .put("actions", actions)
            .put("requiredPermissions", JSONArray(proposal.requiredPermissions))
            .put("confidence", proposal.confidence.toDouble())
            .put("riskLevel", proposal.riskLevel.name)
            .put("editable", proposal.editable)
            .put("createdAt", proposal.createdAt.toEpochMilli())
            .toString()
    }

    const val SCHEMA_VERSION = 1
}
