package com.maino.evolve.observer

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionObservationDemandTest {
    @Test fun noMotionTriggerDoesNotActivateSensors() {
        val flow = AutomationFlow(
            name = "Battery alert",
            nodes = listOf(AutomationNode(type = AutomationBlockType.BATTERY_CHANGED))
        )
        assertFalse(MotionObservationDemand.isRequired(flow))
    }

    @Test fun significantMotionTriggerActivatesSensors() {
        val flow = AutomationFlow(
            name = "Move phone",
            nodes = listOf(AutomationNode(type = AutomationBlockType.SIGNIFICANT_MOTION))
        )
        assertTrue(MotionObservationDemand.isRequired(flow))
    }

    @Test fun devicePickupTriggerActivatesSensors() {
        val flow = AutomationFlow(
            name = "Phone picked up",
            nodes = listOf(AutomationNode(type = AutomationBlockType.DEVICE_PICKUP))
        )
        assertTrue(MotionObservationDemand.isRequired(flow))
    }

    @Test fun opaqueImportedMotionLikeTextDoesNotActivateSensors() {
        val flow = AutomationFlow(
            name = "Imported",
            nodes = listOf(
                AutomationNode(
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    config = mapOf("unmappedType" to "DEVICE_PICKUP")
                )
            )
        )
        assertFalse(MotionObservationDemand.isRequired(flow))
    }
}
