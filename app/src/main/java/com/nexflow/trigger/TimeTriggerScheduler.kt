package com.nexflow.trigger

import com.maino.evolve.engine.NexFlowTimeTriggerCalculator

/** EVOLVE bridge preserving NexFlow's one-shot scheduling semantics. */
object TimeTriggerScheduler {
    fun computeNextFireTime(config: Map<String, String>, now: Long): Long? {
        if (OnceTrigger.isOnce(config)) {
            OnceTrigger.at(config)?.let { return it.takeIf { at -> at > now } }
        }
        val normalized = if (OnceTrigger.isOnce(config)) config + ("repeat" to "DAILY") else config
        return NexFlowTimeTriggerCalculator.computeNextFireTime(normalized, now)
    }
}
