package com.maino.evolve.engine

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.WorkflowRunJournal
import com.maino.evolve.data.WorkflowRunRecord
import com.maino.evolve.data.WorkflowScheduleRecord
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Durable WorkManager entry point. A database compare-and-set claim is the final
 * duplicate-dispatch barrier; only approved workflows and the safe local runtime
 * subset are executable here. Unsupported/device effects remain fail-closed.
 */
class WorkflowScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()
        val database = EvolveDatabase.getInstance(applicationContext)
        val schedules = database.workflowScheduleDao()
        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val before = schedules.findById(scheduleId) ?: return Result.success()

        if (before.state == WorkflowScheduleRecord.CANCELLED ||
            before.state == WorkflowScheduleRecord.COMPLETED ||
            before.state == WorkflowScheduleRecord.BLOCKED
        ) return Result.success()

        if (before.state == WorkflowScheduleRecord.RUNNING) {
            // A process can be killed without delivering cancellation. Let WorkManager
            // retry until the bounded lease expires rather than duplicate an active run.
            if (now - before.updatedAtMillis < CLAIM_LEASE_MILLIS) return Result.retry()
        }

        val claimed = schedules.claimIfDue(scheduleId, now, now - CLAIM_LEASE_MILLIS)
        if (claimed != 1) return Result.success()
        val record = schedules.findById(scheduleId) ?: return Result.success()

        try {
            val workflow = database.workflowDao().getById(record.workflowId)
            if (workflow == null) {
                schedules.finish(scheduleId, WorkflowScheduleRecord.BLOCKED, record.completedRuns, now, null, "Workflow no longer exists.")
                return Result.success()
            }
            val eligibility = WorkflowSchedulePolicy.canDispatch(
                lifecycleStatus = workflow.status,
                userApprovalCurrent = workflow.approvedAt != null,
                triggerEnabled = true,
                scheduleState = record.state,
                nowMillis = now,
                dueAtMillis = record.nextRunAtMillis
            )
            if (!eligibility.allowed) {
                schedules.finish(
                    scheduleId, WorkflowScheduleRecord.BLOCKED, record.completedRuns,
                    now, null, eligibility.reason
                )
                return Result.success()
            }

            val flow = runCatching { AutomationFlowCodec.decode(workflow.steps) }.getOrElse { failure ->
                schedules.finish(
                    scheduleId, WorkflowScheduleRecord.BLOCKED, record.completedRuns, now, null,
                    "Workflow could not be decoded: ${failure.message ?: failure.javaClass.simpleName}"
                )
                return Result.success()
            }

            val eventRepository = EventRepository(database.eventDao())
            val runJournal = WorkflowRunJournal(database.workflowRunDao())
            runJournal.recoverStaleScheduled(now, CLAIM_LEASE_MILLIS)
            val dispatcher = ApprovedWorkflowDispatcher(
                runtimeProvider = { sourceFlow ->
                    AutomationFlowRuntime(
                        actionDispatcher = AutomationRuntimeActionDispatcher { node, _ ->
                        if (node.type == AutomationBlockType.LOG_EVENT) {
                            val message = (node.config["message"] ?: node.title).take(500)
                            eventRepository.record(
                                type = "WORKFLOW_RUNTIME_LOG",
                                source = "SCHEDULED_AUTOMATION",
                                summary = message,
                                attributes = sourceFlow.id
                            )
                            RuntimeActionResult(true, "Local event saved to history.")
                        } else {
                            RuntimeActionResult(false, "No approved local provider handles ${node.type.name}; device and external actions are blocked.")
                        }
                    },
                        maxSteps = 50,
                        maxWaitMillis = 5_000L
                    )
                },
                journal = object : WorkflowExecutionJournal {
                    override suspend fun begin(workflowId: String, workflowName: String, trigger: String): String =
                        runJournal.begin(workflowId, workflowName, trigger)

                    override suspend fun finish(
                        runId: String,
                        state: WorkflowRunTerminalState,
                        trace: List<String>,
                        blockedReason: String?
                    ) {
                        runJournal.finish(
                            id = runId,
                            state = when (state) {
                                WorkflowRunTerminalState.COMPLETED -> WorkflowRunRecord.COMPLETED
                                WorkflowRunTerminalState.BLOCKED -> WorkflowRunRecord.BLOCKED
                                WorkflowRunTerminalState.CANCELLED -> WorkflowRunRecord.CANCELLED
                            },
                            trace = trace,
                            blockedReason = blockedReason
                        )
                    }
                }
            )
            val request = WorkflowAdmissionRequest(
                workflowId = workflow.id,
                lifecycleStatus = workflow.status,
                manualInvocation = false,
                triggerEnabled = true,
                triggerMatched = true,
                nowMillis = now,
                userApprovalCurrent = workflow.approvedAt != null
            )
            val dispatch = dispatcher.dispatch(request, flow, TRIGGER_SCHEDULED)
            val execution = dispatch.execution
            if (!dispatch.started || execution == null || !execution.completed) {
                val reason = execution?.blockedReason ?: dispatch.throttleReason ?: dispatch.admission.reason
                schedules.finish(
                    scheduleId, WorkflowScheduleRecord.BLOCKED, record.completedRuns, now,
                    dispatch.runId, reason
                )
                return Result.success()
            }

            val completedRuns = record.completedRuns + 1
            val next = if (record.intervalMillis > 0L) {
                WorkflowSchedulePolicy.nextOccurrence(
                    previousScheduledAtMillis = record.nextRunAtMillis,
                    intervalMillis = record.intervalMillis,
                    nowMillis = System.currentTimeMillis().coerceAtLeast(1L),
                    completedRuns = completedRuns,
                    maximumRuns = record.maximumRuns
                )
            } else null

            if (next == null) {
                schedules.finish(
                    scheduleId, WorkflowScheduleRecord.COMPLETED, completedRuns,
                    System.currentTimeMillis().coerceAtLeast(1L), dispatch.runId, ""
                )
            } else {
                val updatedAt = System.currentTimeMillis().coerceAtLeast(1L)
                if (schedules.rescheduleAfterSuccess(scheduleId, next, completedRuns, updatedAt, dispatch.runId) == 1) {
                    WorkflowScheduleCoordinator.enqueue(applicationContext, scheduleId, next, append = true)
                }
            }
            return Result.success()
        } catch (cancelled: CancellationException) {
            schedules.releaseInterruptedClaim(scheduleId, System.currentTimeMillis().coerceAtLeast(1L))
            throw cancelled
        } catch (failure: Exception) {
            schedules.finish(
                scheduleId, WorkflowScheduleRecord.BLOCKED, record.completedRuns,
                System.currentTimeMillis().coerceAtLeast(1L), null,
                failure.message ?: failure.javaClass.simpleName
            )
            return Result.success()
        }
    }

    companion object {
        const val KEY_SCHEDULE_ID = "workflow_schedule_id"
        const val TRIGGER_SCHEDULED = "SCHEDULED"
        const val CLAIM_LEASE_MILLIS = 15L * 60L * 1000L
    }
}

/** Small WorkManager adapter; unique work names plus Room claims prevent duplicate runs. */
object WorkflowScheduleCoordinator {
    suspend fun create(
        context: Context,
        database: EvolveDatabase,
        workflowId: String,
        firstRunAtMillis: Long,
        intervalMillis: Long = 0L,
        maximumRuns: Int = 1
    ): Result<String> {
        val workflow = database.workflowDao().getById(workflowId)
            ?: return Result.failure(IllegalArgumentException("Workflow no longer exists."))
        if (workflow.status != "APPROVED" || workflow.approvedAt == null) {
            return Result.failure(IllegalStateException("Only currently approved workflows can be scheduled."))
        }
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val spec = WorkflowScheduleSpec(id, workflowId, firstRunAtMillis, intervalMillis, maximumRuns)
        val validation = WorkflowSchedulePolicy.validate(spec, now)
        if (!validation.allowed) return Result.failure(IllegalArgumentException(validation.reason))
        return runCatching {
            database.workflowScheduleDao().insert(
                WorkflowScheduleRecord(
                    id = id,
                    workflowId = workflowId,
                    nextRunAtMillis = firstRunAtMillis,
                    intervalMillis = intervalMillis,
                    maximumRuns = maximumRuns,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
            enqueue(context, id, firstRunAtMillis)
            id
        }
    }

    suspend fun cancel(context: Context, database: EvolveDatabase, scheduleId: String): Boolean {
        val changed = database.workflowScheduleDao().cancel(scheduleId, System.currentTimeMillis().coerceAtLeast(1L))
        if (changed == 1) WorkManager.getInstance(context).cancelUniqueWork(uniqueName(scheduleId))
        return changed == 1
    }
    fun enqueue(context: Context, scheduleId: String, dueAtMillis: Long, append: Boolean = false) {
        val delay = (dueAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<WorkflowScheduleWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(WorkflowScheduleWorker.KEY_SCHEDULE_ID to scheduleId))
            .addTag("maino-workflow-schedule")
            .build()
        val policy = if (append) ExistingWorkPolicy.APPEND else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(uniqueName(scheduleId), policy, request)
    }

    fun cancel(context: Context, scheduleId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(scheduleId))
    }

    /**
     * Re-enqueue scheduled rows and expired RUNNING claims after process recovery.
     * Unique work plus the Room compare-and-set claim prevents duplicate dispatch.
     */
    fun reconcile(
        context: Context,
        records: List<WorkflowScheduleRecord>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val staleBefore = (nowMillis.coerceAtLeast(1L) - WorkflowScheduleWorker.CLAIM_LEASE_MILLIS)
            .coerceAtLeast(0L)
        records.filter { record ->
            record.state == WorkflowScheduleRecord.SCHEDULED ||
                (record.state == WorkflowScheduleRecord.RUNNING && record.updatedAtMillis <= staleBefore)
        }.forEach { enqueue(context, it.id, it.nextRunAtMillis) }
    }

    private fun uniqueName(scheduleId: String) = "maino-workflow-schedule-$scheduleId"
}
