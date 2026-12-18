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
