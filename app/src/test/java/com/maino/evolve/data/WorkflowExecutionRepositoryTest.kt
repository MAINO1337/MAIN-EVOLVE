package com.maino.evolve.data

import org.junit.Assert.*
import org.junit.Test

class WorkflowExecutionRepositoryTest {
    @Test fun executionKeyIsStableForSameEventDelivery() {
        val first = WorkflowExecutionRepository.executionKey("flow-1", "event-7", "trigger-2")
        val repeated = WorkflowExecutionRepository.executionKey("flow-1", "event-7", "trigger-2")
        assertEquals(first, repeated)
        assertEquals(64, first.length)
    }

    @Test fun differentEventsNeverShareAnExecutionKey() {
        val first = WorkflowExecutionRepository.executionKey("flow-1", "event-7", "trigger-2")
        val second = WorkflowExecutionRepository.executionKey("flow-1", "event-8", "trigger-2")
        assertNotEquals(first, second)
    }

    @Test fun workflowAndTriggerArePartOfExecutionIdentity() {
        val first = WorkflowExecutionRepository.executionKey("flow-1", "event-7", "trigger-2")
        val changedTrigger = WorkflowExecutionRepository.executionKey("flow-1", "event-7", "trigger-3")
        val changedWorkflow = WorkflowExecutionRepository.executionKey("flow-2", "event-7", "trigger-2")
        assertNotEquals(first, changedTrigger)
        assertNotEquals(first, changedWorkflow)
    }
}
