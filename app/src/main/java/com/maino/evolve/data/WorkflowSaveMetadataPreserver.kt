package com.maino.evolve.data

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow

/**
 * The editor intentionally hides the system-generated ONCE timestamp. Preserve it when
 * the same trigger configuration is saved again, but never carry it across schedule edits.
 */
object WorkflowSaveMetadataPreserver {
    fun preserveOneShotTimestamps(incoming: AutomationFlow, existing: AutomationFlow): AutomationFlow {
        val previousById = existing.nodes.associateBy { it.id }
        val nodes = incoming.nodes.map { node ->
            if (node.type != AutomationBlockType.TIME_OF_DAY ||
                (node.config["repeat"] ?: "DAILY").uppercase() != "ONCE" ||
                node.config.containsKey("once_at")
            ) {
                node
            } else {
                val previous = previousById[node.id]
                val previousStamp = previous?.config?.get("once_at")
                val sameTriggerConfig = previous?.type == AutomationBlockType.TIME_OF_DAY &&
                    previous.config - "once_at" == node.config - "once_at"
                if (sameTriggerConfig && !previousStamp.isNullOrBlank()) {
                    node.copy(config = node.config + ("once_at" to previousStamp))
                } else {
                    node
                }
            }
        }
        return incoming.copy(nodes = nodes)
    }
}
