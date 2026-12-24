package com.maino.evolve.engine

/**
 * Deterministic schedule rules shared by the Android scheduler and tests.
 *
 * Times are epoch milliseconds. Recurrence is elapsed-time based (not wall-clock
 * daily scheduling), so device timezone changes cannot silently move a run.
 */
data class WorkflowScheduleSpec(
    val scheduleId: String,
    val workflowId: String,
    val firstRunAtMillis: Long,
    val intervalMillis: Long = 0L,
    val maximumRuns: Int = 1
) {
    val isRecurring: Boolean get() = intervalMillis > 0L
}

data class ScheduleDecision(
    val allowed: Boolean,
    val reason: String
)

object WorkflowSchedulePolicy {
    const val MINIMUM_INTERVAL_MILLIS = 15 * 60 * 1000L
    const val MAXIMUM_INTERVAL_MILLIS = 365L * 24 * 60 * 60 * 1000
    const val MAXIMUM_RUNS = 10_000

    fun validate(spec: WorkflowScheduleSpec, nowMillis: Long): ScheduleDecision {
        if (spec.scheduleId.isBlank() || spec.workflowId.isBlank()) {
            return deny("Schedule and workflow identifiers are required.")
        }
        if (nowMillis <= 0L || spec.firstRunAtMillis <= nowMillis) {
            return deny("The first run must be scheduled in the future.")
        }
        if (spec.intervalMillis < 0L ||
            (spec.intervalMillis > 0L && spec.intervalMillis < MINIMUM_INTERVAL_MILLIS) ||
            spec.intervalMillis > MAXIMUM_INTERVAL_MILLIS
        ) {
            return deny("Recurring intervals must be between 15 minutes and 365 days.")
        }
        if (spec.maximumRuns !in 1..MAXIMUM_RUNS ||
            (!spec.isRecurring && spec.maximumRuns != 1)
        ) {
            return deny("Run count must be 1–10,000; one-time schedules allow exactly one run.")
        }
        if (spec.firstRunAtMillis > Long.MAX_VALUE - spec.intervalMillis) {
            return deny("Schedule time overflows the supported clock range.")
        }
        return ScheduleDecision(true, "Schedule is valid.")
    }

    /**
     * Returns the next cadence slot strictly after now. Missed slots are skipped
     * rather than replayed in a burst after reboot or long device downtime.
     */
    fun nextOccurrence(
        previousScheduledAtMillis: Long,
        intervalMillis: Long,
        nowMillis: Long,
        completedRuns: Int,
        maximumRuns: Int
    ): Long? {
        if (previousScheduledAtMillis <= 0L || intervalMillis < MINIMUM_INTERVAL_MILLIS ||
            nowMillis <= 0L || completedRuns < 0 || maximumRuns !in 1..MAXIMUM_RUNS ||
            completedRuns >= maximumRuns
        ) return null
        val firstNext = safeAdd(previousScheduledAtMillis, intervalMillis) ?: return null
        if (firstNext > nowMillis) return firstNext
        val missed = ((nowMillis - firstNext) / intervalMillis) + 1L
        if (missed > (Long.MAX_VALUE - firstNext) / intervalMillis) return null
        return safeAdd(firstNext, missed * intervalMillis)
    }

    fun canDispatch(
        lifecycleStatus: String,
        userApprovalCurrent: Boolean,
        triggerEnabled: Boolean,
        scheduleState: String,
        nowMillis: Long,
        dueAtMillis: Long
    ): ScheduleDecision {
        if (scheduleState != "RUNNING") return deny("Schedule must hold the atomic RUNNING claim before dispatch.")
        if (lifecycleStatus != "APPROVED") return deny("Scheduled execution requires an approved workflow.")
        if (!userApprovalCurrent) return deny("Workflow approval is missing or no longer current.")
        if (!triggerEnabled) return deny("Scheduled trigger has been disabled.")
        if (nowMillis <= 0L || dueAtMillis <= 0L || nowMillis < dueAtMillis) {
            return deny("Scheduled execution is not due yet.")
        }
        return ScheduleDecision(true, "Scheduled execution is eligible for admission checks.")
    }

    private fun safeAdd(left: Long, right: Long): Long? =
        if (right > 0L && left > Long.MAX_VALUE - right) null else left + right

    private fun deny(reason: String) = ScheduleDecision(false, reason)
}
