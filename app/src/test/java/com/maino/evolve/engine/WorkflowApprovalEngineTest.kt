package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowApprovalEngineTest {
    private fun validFlow(): AutomationFlow {
        val trigger = AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        return AutomationFlow(
            id = "approval-test",
            name = "Approval test",
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection("trigger", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
    }

    private fun withTrigger(type: AutomationBlockType): AutomationFlow {
        val flow = validFlow()
        return flow.copy(nodes = flow.nodes.map {
            if (it.id == "trigger") {
                val config = if (type == AutomationBlockType.TIME_OF_DAY) {
                    it.config + ("time" to "08:30") + ("repeat" to "DAILY")
                } else {
                    it.config
                }
                it.copy(type = type, config = config)
            } else it
        })
    }

    @Test fun explicitConfirmationIsRequired() {
        assertTrue(WorkflowApprovalEngine().approve(validFlow(), false).isFailure)
    }

    @Test fun exactFlowDefinitionIsBoundToReceipt() {
        val flow = validFlow()
        val engine = WorkflowApprovalEngine()
        val receipt = engine.approve(flow, true, approvedAt = 123L).getOrThrow()
        assertTrue(engine.isCurrent(flow, receipt))
        assertFalse(engine.isCurrent(flow.copy(name = "Changed"), receipt))
    }

    @Test fun approvedUiActionsCarryAnExplicitAccessibilityControlCapability() {
        val trigger = AutomationNode(id = "ui-trigger", type = AutomationBlockType.TRIGGER)
        val tap = AutomationNode(
            id = "ui-tap",
            type = AutomationBlockType.UI_TAP_NODE,
            config = mapOf("packageName" to "com.example.app", "resourceId" to "com.example.app:id/continue")
        )
        val end = AutomationNode(id = "ui-end", type = AutomationBlockType.END)
        val flow = AutomationFlow(
            id = "ui-approval",
            name = "UI approval",
            nodes = listOf(trigger, tap, end),
            connections = listOf(AutomationConnection("ui-trigger", "NEXT", "ui-tap"), AutomationConnection("ui-tap", "NEXT", "ui-end"))
        )
        val assessment = WorkflowApprovalEngine().assess(flow)
        assertTrue(assessment.blockedReasons.toString(), assessment.approvable)
        assertTrue("ACCESSIBILITY_CONTROL" in assessment.requiredCapabilities)
    }

    @Test fun everyImplementedEventTriggerCanPassApprovalAdmission() {
        val supported = listOf(
            AutomationBlockType.TRIGGER,
            AutomationBlockType.WIFI_CONNECTED,
            AutomationBlockType.WIFI_DISCONNECTED,
            AutomationBlockType.NETWORK_AVAILABLE,
            AutomationBlockType.NETWORK_LOST,
            AutomationBlockType.NETWORK_VALIDATED,
            AutomationBlockType.NETWORK_UNVALIDATED,
            AutomationBlockType.BATTERY_CHANGED,
            AutomationBlockType.POWER_CONNECTED,
            AutomationBlockType.POWER_DISCONNECTED,
            AutomationBlockType.SCREEN_STATE,
            AutomationBlockType.TIME_OF_DAY,
            AutomationBlockType.APP_FOREGROUND,
            AutomationBlockType.SIGNIFICANT_MOTION,
            AutomationBlockType.DEVICE_PICKUP,
            AutomationBlockType.NOTIFICATION_RECEIVED
        )
        supported.forEach { type ->
            val assessment = WorkflowApprovalEngine().assess(withTrigger(type))
            assertTrue("${type.name}: ${assessment.blockedReasons}", assessment.approvable)
        }
    }

    @Test fun notificationTriggerCarriesItsExplicitListenerCapability() {
        val assessment = WorkflowApprovalEngine().assess(withTrigger(AutomationBlockType.NOTIFICATION_RECEIVED))
        assertTrue(assessment.approvable)
        assertTrue("NOTIFICATION_LISTENER_ACCESS" in assessment.requiredCapabilities)
    }

    @Test fun unsupportedBlocksCannotBeApproved() {
        val flow = validFlow().copy(
            nodes = validFlow().nodes + AutomationNode(
                id = "unsupported",
                type = AutomationBlockType.OPAQUE_IMPORTED
            )
        )
        val assessment = WorkflowApprovalEngine().assess(flow)
        assertFalse(assessment.approvable)
        assertTrue(assessment.blockedReasons.isNotEmpty())
    }

    @Test fun delimiterInjectionCannotCollideApprovalFingerprints() {
        val flow = validFlow()
        val first = flow.copy(nodes = flow.nodes.map {
            if (it.id == "log") it.copy(config = mapOf("a" to "x\nb=y")) else it
        })
        val second = flow.copy(nodes = flow.nodes.map {
            if (it.id == "log") it.copy(config = mapOf("a" to "x", "b" to "y")) else it
        })
        val engine = WorkflowApprovalEngine()
        val receipt = engine.approve(first, true).getOrThrow()
        assertFalse(engine.isCurrent(second, receipt))
        assertNotEquals(
            engine.assess(first).scopeFingerprint,
            engine.assess(second).scopeFingerprint
        )
    }
}
