package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class WorkflowSafetyGateTest {
    private val gate = WorkflowSafetyGate()

    @Test fun permitsKnownReadOnlyLocalOperations() {
        assertTrue(gate.evaluate("CHECK_NETWORK").allowedInSandbox)
        assertTrue(gate.evaluate("WAIT").allowedInSandbox)
        assertFalse(gate.evaluate("CHECK_NETWORK").executableInCurrentBuild)
    }

    @Test fun permitsOnlyRecognisedTriggers() {
        assertTrue(gate.evaluate("TRIGGER:NETWORK_LOST").allowedInSandbox)
        assertFalse(gate.evaluate("TRIGGER:UNKNOWN").allowedInSandbox)
    }

    @Test fun blocksExternalSideEffectsAndFlagsApproval() {
        val decision = gate.evaluate("SEND_MESSAGE")
        assertFalse(decision.allowedInSandbox)
        assertTrue(decision.requiresUserApproval)
        assertFalse(decision.approvalPathAvailable)
        assertFalse(decision.executableInCurrentBuild)
    }

    @Test fun approvalRequirementDoesNotImplyAnApprovalMechanismExists() {
        val decision = gate.evaluate("EXTERNAL:CHANGE_SETTING")
        assertTrue(decision.requiresUserApproval)
        assertFalse(decision.approvalPathAvailable)
        assertFalse(decision.allowedInSandbox)
        assertFalse(decision.executableInCurrentBuild)
    }

    @Test fun rejectsUnrecognisedCommands() {
        assertEquals(WorkflowRisk.UNSUPPORTED, gate.evaluate("RUN_SHELL").risk)
    }
}
