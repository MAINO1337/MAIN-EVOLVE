package com.maino.evolve.observer

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow

/** Pure policy for deciding whether an approved graph needs motion hardware. */
object MotionObservationDemand {
    private val motionTriggers = setOf(
        AutomationBlockType.SIGNIFICANT_MOTION,
        AutomationBlockType.DEVICE_PICKUP
    )

    fun isRequired(flow: AutomationFlow): Boolean =
        flow.nodes.any { node -> node.type in motionTriggers }
}
