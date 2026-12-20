package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowEventRouterTest {
    @Test fun routesWifiTransitionsOnlyToMatchingTrigger() {
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.WIFI_CONNECTED, emptyMap(), "WIFI_CONNECTED", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.WIFI_CONNECTED, emptyMap(), "WIFI_DISCONNECTED", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.WIFI_DISCONNECTED, emptyMap(), "WIFI_DISCONNECTED", ""))
    }

    @Test fun filtersForegroundAppByPackageName() {
        val config = mapOf("packageName" to "com.example.target")
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.APP_FOREGROUND, config,
            "APP_FOREGROUND", "packageName=com.example.target"))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.APP_FOREGROUND, config,
            "APP_FOREGROUND", "packageName=com.example.other"))
    }

    @Test fun supportsBatteryPowerAndScreenStateFilters() {
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.BATTERY_CHANGED, emptyMap(), "BATTERY_STATE", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.POWER_CONNECTED, emptyMap(), "POWER_CONNECTED", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.POWER_DISCONNECTED, emptyMap(), "POWER_DISCONNECTED", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.POWER_DISCONNECTED, emptyMap(), "POWER_CONNECTED", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.SCREEN_STATE, mapOf("state" to "OFF"), "SCREEN_OFF", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.SCREEN_STATE, mapOf("state" to "OFF"), "SCREEN_ON", ""))
    }

    @Test fun routesDefaultNetworkAvailabilityAndLoss() {
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_AVAILABLE, emptyMap(), "NETWORK_AVAILABLE", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_LOST, emptyMap(), "NETWORK_LOST", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_AVAILABLE, emptyMap(), "NETWORK_LOST", ""))
    }

    @Test fun routesValidatedInternetTransitionsWithCapabilityFilters() {
        val attributes = "wifi=true;validated=true;metered=false"
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_VALIDATED,
            mapOf("wifi" to "true", "metered" to "false"), "NETWORK_VALIDATED", attributes))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_VALIDATED,
            mapOf("wifi" to "false"), "NETWORK_VALIDATED", attributes))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_UNVALIDATED,
            emptyMap(), "NETWORK_UNVALIDATED", "wifi=false;validated=false;metered=true"))
    }

    @Test fun networkCapabilityFiltersFailClosedWhenMissingOrMalformed() {
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_VALIDATED,
            mapOf("wifi" to "true"), "NETWORK_VALIDATED", "validated=true"))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_VALIDATED,
            mapOf("wifi" to "yes"), "NETWORK_VALIDATED", "wifi=true;validated=true;metered=false"))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.NETWORK_AVAILABLE,
            mapOf("wifi" to "true"), "NETWORK_AVAILABLE", ""))
    }

    @Test fun supportsMultipleOrEntryTriggersWithoutRequiringExactlyOne() {
        val nodes = listOf(
            com.maino.evolve.automation.AutomationNode(type = AutomationBlockType.WIFI_CONNECTED),
            com.maino.evolve.automation.AutomationNode(type = AutomationBlockType.BATTERY_CHANGED)
        )
        assertTrue(WorkflowEventRouter.hasMatchingTrigger(nodes, "WIFI_CONNECTED", "") == nodes[0])
        assertTrue(WorkflowEventRouter.hasMatchingTrigger(nodes, "BATTERY_STATE", "percent=50") == nodes[1])
        assertTrue(WorkflowEventRouter.hasMatchingTrigger(nodes, "SCREEN_ON", "") == null)
    }

    @Test fun duplicateMatchingTriggerNodesStillProduceOneAdmissionDecision() {
        val nodes = listOf(
            com.maino.evolve.automation.AutomationNode(type = AutomationBlockType.WIFI_CONNECTED),
            com.maino.evolve.automation.AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        )
        assertTrue(WorkflowEventRouter.hasMatchingTrigger(nodes, "WIFI_CONNECTED", "") == nodes[0])
    }


    @Test fun routesHardwareMotionTriggersOnlyToTheirMatchingEventType() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.SIGNIFICANT_MOTION,
            emptyMap(),
            "SIGNIFICANT_MOTION",
            "sensor=significant_motion"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.SIGNIFICANT_MOTION,
            emptyMap(),
            "DEVICE_PICKUP",
            "sensors=proximity,accelerometer"
        ))
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.DEVICE_PICKUP,
            emptyMap(),
            "DEVICE_PICKUP",
            "sensors=proximity,accelerometer"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.DEVICE_PICKUP,
            emptyMap(),
            "SIGNIFICANT_MOTION",
            "sensor=significant_motion"
        ))
    }

    @Test fun genericTriggerRequiresExactConfiguredEvent() {
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.TRIGGER, mapOf("event" to "CUSTOM_EVENT"), "CUSTOM_EVENT", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.TRIGGER, mapOf("event" to "CUSTOM_EVENT"), "OTHER", ""))
    }
}
