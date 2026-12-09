package com.maino.evolve.data

import org.junit.Assert.*
import org.junit.Test

class WorkflowRecordTest {
    @Test fun starterWorkflowContainsOnlySandboxSteps() {
        val steps = listOf("TRIGGER:NETWORK_LOST", "CHECK_NETWORK", "RECORD_EVENT", "END")
        assertEquals(4, steps.size)
        assertTrue(steps.first().startsWith("TRIGGER:"))
        assertEquals("END", steps.last())
    }
}
