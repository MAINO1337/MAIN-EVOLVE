package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowSchedulePolicyTest {
    private fun spec(
        first: Long = 20_000L,
        interval: Long = 0L,
        runs: Int = 1
    ) = WorkflowScheduleSpec("schedule-1", "workflow-1", first, interval, runs)

    @Test fun acceptsFutureOneTimeSchedule() {
        assertTrue(WorkflowSchedulePolicy.validate(spec(), 10_000L).allowed)
    }

    @Test fun rejectsPastAndImmediateSchedule() {
        assertFalse(WorkflowSchedulePolicy.validate(spec(first = 10_000L), 10_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.validate(spec(first = 9_999L), 10_000L).allowed)
    }

    @Test fun rejectsIntervalsBelowWorkManagerMinimumAndAboveMaximum() {
        assertFalse(WorkflowSchedulePolicy.validate(
            spec(interval = WorkflowSchedulePolicy.MINIMUM_INTERVAL_MILLIS - 1, runs = 2), 10_000L
        ).allowed)
        assertFalse(WorkflowSchedulePolicy.validate(
            spec(interval = WorkflowSchedulePolicy.MAXIMUM_INTERVAL_MILLIS + 1, runs = 2), 10_000L
        ).allowed)
    }

    @Test fun rejectsInvalidRunCountsAndOneTimeRepeat() {
        assertFalse(WorkflowSchedulePolicy.validate(spec(runs = 0), 10_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.validate(spec(runs = 2), 10_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.validate(
            spec(interval = WorkflowSchedulePolicy.MINIMUM_INTERVAL_MILLIS, runs = WorkflowSchedulePolicy.MAXIMUM_RUNS + 1),
            10_000L
        ).allowed)
    }

    @Test fun requiresApprovedCurrentEnabledScheduleAndDueTime() {
        val base = WorkflowSchedulePolicy.canDispatch("APPROVED", true, true, "SCHEDULED", 20_000L, 20_000L)
        assertTrue(base.allowed)
        assertFalse(WorkflowSchedulePolicy.canDispatch("DRAFT", true, true, "SCHEDULED", 20_000L, 20_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.canDispatch("APPROVED", false, true, "SCHEDULED", 20_000L, 20_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.canDispatch("APPROVED", true, false, "SCHEDULED", 20_000L, 20_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.canDispatch("APPROVED", true, true, "RUNNING", 20_000L, 20_000L).allowed)
        assertFalse(WorkflowSchedulePolicy.canDispatch("APPROVED", true, true, "SCHEDULED", 19_999L, 20_000L).allowed)
    }

    @Test fun nextOccurrenceUsesStableCadenceAndSkipsMissedRuns() {
        val interval = WorkflowSchedulePolicy.MINIMUM_INTERVAL_MILLIS
        assertEquals(20_000L + interval, WorkflowSchedulePolicy.nextOccurrence(20_000L, interval, 20_000L, 1, 5))
        assertEquals(20_000L + interval * 4, WorkflowSchedulePolicy.nextOccurrence(20_000L, interval, 20_000L + interval * 3, 1, 5))
    }

    @Test fun nextOccurrenceStopsAtMaximumRunsAndRejectsInvalidInput() {
        val interval = WorkflowSchedulePolicy.MINIMUM_INTERVAL_MILLIS
        assertNull(WorkflowSchedulePolicy.nextOccurrence(20_000L, interval, 20_000L, 5, 5))
        assertNull(WorkflowSchedulePolicy.nextOccurrence(20_000L, 1L, 20_000L, 1, 5))
        assertNull(WorkflowSchedulePolicy.nextOccurrence(0L, interval, 20_000L, 1, 5))
    }

    @Test fun overflowNeverWrapsToAnImmediateRun() {
        assertFalse(WorkflowSchedulePolicy.validate(
            spec(first = Long.MAX_VALUE - 5, interval = 10, runs = 2), 10_000L
        ).allowed)
        assertNull(WorkflowSchedulePolicy.nextOccurrence(
            Long.MAX_VALUE - 1_000, WorkflowSchedulePolicy.MINIMUM_INTERVAL_MILLIS,
            Long.MAX_VALUE - 1, 1, 5
        ))
    }
}
