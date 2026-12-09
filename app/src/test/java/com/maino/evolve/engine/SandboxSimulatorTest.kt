package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class SandboxSimulatorTest {
    private val simulator = SandboxSimulator()

    @Test fun simulatesOnlyAgainstVirtualState() {
        val initial = SimulationState(networkAvailable = false, batteryPercent = 42)
        val candidate = WorkflowCandidate(
            "draft", "Network check",
            listOf("TRIGGER:NETWORK_LOST", "CHECK_NETWORK", "RECORD_EVENT", "END"), 0
        )
        val result = simulator.run(candidate, "NETWORK_LOST", initial)
        assertTrue(result.completed)
        assertEquals(1, result.finalState.simulatedRecords)
        assertEquals(0, initial.simulatedRecords)
        assertTrue(result.trace.any { it.contains("networkAvailable=false") })
    }

    @Test fun rejectsMismatchedTrigger() {
        val candidate = WorkflowCandidate("draft", "Wrong trigger", listOf("TRIGGER:NETWORK_LOST", "END"), 0)
        val result = simulator.run(candidate, "POWER_CONNECTED")
        assertFalse(result.completed)
        assertNotNull(result.blockedReason)
    }

    @Test fun blocksExternalSideEffects() {
        val candidate = WorkflowCandidate("draft", "Unsafe",
            listOf("TRIGGER:NETWORK_LOST", "SEND_MESSAGE", "END"), 0)
        val result = simulator.run(candidate, "NETWORK_LOST")
        assertFalse(result.completed)
        assertTrue(result.trace.any { it.startsWith("BLOCKED:") })
    }

    @Test fun rejectsInvalidStructureBeforeSimulation() {
        val candidate = WorkflowCandidate("draft", "No trigger", listOf("CHECK_NETWORK", "END"), 0)
        val result = simulator.run(candidate, "NETWORK_LOST")
        assertFalse(result.completed)
        assertTrue(result.trace.single().startsWith("BLOCKED:"))
    }
}
