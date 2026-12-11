package com.maino.evolve.engine

import com.maino.evolve.automation.*
import org.junit.Assert.*
import org.junit.Test

class WorkflowApprovalEngineTest {
    private fun validFlow(): AutomationFlow {
        val trigger = AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER,
            config = mapOf("eventType" to "NETWORK_AVAILABLE"))
        val log = AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        return AutomationFlow(id = "network-flow", name = "Network routine",
            nodes = listOf(trigger, log, end),
            connections = listOf(AutomationConnection("trigger", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")))
    }

    @Test fun requiresExplicitConfirmation() {
        assertTrue(WorkflowApprovalEngine().approve(validFlow(), false).isFailure)
    }

    @Test fun receiptIsBoundToExactFlowDefinition() {
        val flow = validFlow()
        val engine = WorkflowApprovalEngine()
        val receipt = engine.approve(flow, true).getOrThrow()
        assertTrue(engine.isCurrent(flow, receipt))
        assertFalse(engine.isCurrent(flow.copy(name = "Different purpose"), receipt))
    }

    @Test fun receiptIsBoundToCapabilities() {
        val flow = validFlow()
        val engine = WorkflowApprovalEngine()
        val receipt = engine.approve(flow, true).getOrThrow()
        assertFalse(engine.isCurrent(flow, receipt.copy(approvedCapabilities = setOf("UNRELATED_PRIVILEGE"))))
    }

    @Test fun rejectsUnsupportedImportedBlocks() {
        val flow = validFlow()
        val changed = flow.copy(nodes = flow.nodes + AutomationNode(
            id = "opaque", type = AutomationBlockType.OPAQUE_IMPORTED))
        assertFalse(WorkflowApprovalEngine().assess(changed).approvable)
    }

    @Test fun rejectsNotificationActionUntilRuntimeAdapterExists() {
        val flow = validFlow().copy(nodes = listOf(
            AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
            AutomationNode(id = "notify", type = AutomationBlockType.SHOW_NOTIFICATION,
                config = mapOf("message" to "hello")),
            AutomationNode(id = "end", type = AutomationBlockType.END)
        ), connections = listOf(
            AutomationConnection("trigger", "NEXT", "notify"),
            AutomationConnection("notify", "NEXT", "end")
        ))
        val assessment = WorkflowApprovalEngine().assess(flow)
        assertFalse(assessment.approvable)
        assertTrue(assessment.blockedReasons.any { it.contains("SHOW_NOTIFICATION") })
        assertTrue(WorkflowApprovalEngine().approve(flow, true).isFailure)
    }

    @Test fun approvalFingerprintSeparatesDelimiterInjectionInConfigValues() {
        val original = validFlow()
        val originalLog = original.nodes.first { it.id == "log" }
        val first = original.copy(nodes = original.nodes.map {
            if (it.id == "log") it.copy(config = mapOf("a" to "x\\nb=y")) else it
        })
        val second = original.copy(nodes = original.nodes.map {
            if (it.id == "log") it.copy(config = mapOf("a" to "x", "b" to "y")) else it
        })
        assertEquals(originalLog.id, first.nodes.first { it.id == "log" }.id)
        val engine = WorkflowApprovalEngine()
        val receipt = engine.approve(first, true).getOrThrow()
        assertFalse("Different config maps must never share an approval scope.", engine.isCurrent(second, receipt))
    }

}
