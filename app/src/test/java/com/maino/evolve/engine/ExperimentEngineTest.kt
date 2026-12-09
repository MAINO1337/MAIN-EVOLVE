package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class ExperimentEngineTest {
    private val engine = ExperimentEngine()

    @Test fun rejectsCandidateWithoutTrigger() {
        assertFalse(engine.evaluate(listOf(WorkflowCandidate("a", "bad", listOf("WAIT", "END"), 1))).single().valid)
    }

    @Test fun acceptsBoundedSafeCandidate() {
        assertTrue(engine.evaluate(listOf(WorkflowCandidate(
            "b", "good", listOf("TRIGGER:NETWORK_LOST", "CHECK", "END"), 5
        ))).single().valid)
    }

    @Test fun rejectsExternalAndUnknownOperations() {
        val external = WorkflowCandidate("x", "external",
            listOf("TRIGGER:NETWORK_LOST", "SEND_MESSAGE", "END"), 1)
        val unknown = WorkflowCandidate("y", "unknown",
            listOf("TRIGGER:NETWORK_LOST", "RUN_SHELL", "END"), 1)
        assertFalse(engine.evaluate(listOf(external)).single().valid)
        assertFalse(engine.evaluate(listOf(unknown)).single().valid)
    }

    @Test fun requiresTriggerFirstAndEndLast() {
        val badOrder = WorkflowCandidate("x", "bad order",
            listOf("CHECK", "TRIGGER:NETWORK_LOST", "END"), 1)
        assertFalse(engine.evaluate(listOf(badOrder)).single().valid)
    }

    @Test fun sortsByFitness() {
        val cheap = WorkflowCandidate("a", "cheap", listOf("TRIGGER:NETWORK_LOST", "END"), 1)
        val costly = WorkflowCandidate("b", "costly", listOf("TRIGGER:NETWORK_LOST", "END"), 50)
        assertEquals("a", engine.evaluate(listOf(costly, cheap)).first().candidate.id)
    }
}
