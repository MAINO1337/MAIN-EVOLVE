package com.nexflow.trigger

import com.maino.evolve.engine.NexFlowTimeTriggerCalculator

/** Compatibility bridge to EVOLVE's already-integrated NexFlow time-trigger calculation. */
object TimeTriggerScheduler {
    fun computeNextFireTime(config: Map<String, String>, now: Long): Long? =
        NexFlowTimeTriggerCalculator.computeNextFireTime(config, now)
}
