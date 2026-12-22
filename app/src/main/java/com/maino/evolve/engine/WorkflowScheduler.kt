package com.maino.evolve.engine

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import androidx.work.Data
import androidx.room.withTransaction
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.WorkflowExecutionRecord
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.data.WorkflowRecord
import java.util.UUID
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first

/** WorkManager-backed queue. Work survives process death and is restored after reboot by WorkManager. */
object WorkflowScheduler {
    fun enqueue(context: Context, workflowId: String, trigger: String = "MANUAL") {
        require(workflowId.isNotBlank())
        val request = OneTimeWorkRequestBuilder<WorkflowExecutionWorker>()
            .setInputData(Data.Builder().putString(WorkflowExecutionWorker.KEY_WORKFLOW_ID, workflowId)
                .putString(WorkflowExecutionWorker.KEY_TRIGGER, trigger).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // Distinct observed events are serialized instead of being silently discarded
        // while a previous invocation of this workflow is queued or running.
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(workflowId) + "-events", ExistingWorkPolicy.APPEND_OR_REPLACE, request
        )
    }

    fun schedulePeriodic(context: Context, workflowId: String, intervalMinutes: Long, trigger: String = "MANUAL") {
        require(workflowId.isNotBlank())
        require(intervalMinutes in 15L..10_080L) { "Repeat interval must be between 15 minutes and 7 days." }
        val request = PeriodicWorkRequestBuilder<WorkflowExecutionWorker>(intervalMinutes, TimeUnit.MINUTES)
            .setInputData(Data.Builder().putString(WorkflowExecutionWorker.KEY_WORKFLOW_ID, workflowId)
                .putString(WorkflowExecutionWorker.KEY_TRIGGER, trigger).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            uniqueName(workflowId) + "-periodic", ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }

    /**
     * Durable local-time schedule. A one-time request is appended after each run,
     * avoiding periodic-work drift and surviving process death/reboot through WorkManager.
     */
    fun scheduleDaily(context: Context, workflowId: String, timeOfDay: String) {
        require(workflowId.isNotBlank())
        val time = LocalTime.parse(timeOfDay)
        val now = ZonedDateTime.now()
        var next = now.withHour(time.hour).withMinute(time.minute).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next).toMillis().coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<WorkflowExecutionWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder()
                .putString(WorkflowExecutionWorker.KEY_WORKFLOW_ID, workflowId)
                .putString(WorkflowExecutionWorker.KEY_TRIGGER, "TIME_OF_DAY")
                .putString(WorkflowExecutionWorker.KEY_TIME_OF_DAY, timeOfDay)
                .build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(workflowId) + "-daily", ExistingWorkPolicy.APPEND_OR_REPLACE, request
        )
    }

    private const val TIME_TRIGGER_TAG = "maino-evolve-time-trigger"

    private fun workflowTimeTag(workflowId: String) = "$TIME_TRIGGER_TAG:$workflowId"
    private fun timeTriggerName(workflowId: String, triggerId: String) =
        uniqueName(workflowId) + "-time-" + triggerId

    /**
     * Durable per-trigger scheduling. The next local occurrence is calculated by the
     * Apache-2.0 NexFlow time-trigger algorithm, then WorkManager owns process/reboot recovery.
     */
    fun scheduleTimeTrigger(
        context: Context,
        workflowId: String,
        triggerId: String,
        config: Map<String, String>,
        append: Boolean = false
    ) {
        val nextAt = NexFlowTimeTriggerCalculator.computeNextFireTime(config, System.currentTimeMillis()) ?: return
        val delay = (nextAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<WorkflowExecutionWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder()
                .putString(WorkflowExecutionWorker.KEY_WORKFLOW_ID, workflowId)
                .putString(WorkflowExecutionWorker.KEY_TRIGGER, "TIME_OF_DAY")
                .putString(WorkflowExecutionWorker.KEY_TIME_TRIGGER_ID, triggerId)
                .build())
            .addTag(TIME_TRIGGER_TAG)
            .addTag(workflowTimeTag(workflowId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            timeTriggerName(workflowId, triggerId),
            if (append) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            request
        )
    }

    /** Cancel every schedule when approval is absent; otherwise reconcile this graph's time triggers. */
    suspend fun syncApprovedSchedules(
        context: Context,
        workflowId: String,
        approvalRepository: WorkflowApprovalRepository
    ) {
        if (!WorkflowExecutionSettings.isEnabled(context) || !approvalRepository.isApprovedAndCurrent(workflowId)) {
            cancel(context, workflowId)
            return
        }
        syncTimeTriggers(context, workflowId, approvalRepository)
    }

    /** Rebuild this workflow's alarm chain from its currently approved graph. */
    suspend fun syncTimeTriggers(
        context: Context,
        workflowId: String,
        approvalRepository: WorkflowApprovalRepository
    ) = withContext(Dispatchers.IO) {
        val database = EvolveDatabase.getInstance(context)
        val record = database.workflowDao().findById(workflowId)
        val workManager = WorkManager.getInstance(context)
        if (!WorkflowExecutionSettings.isEnabled(context)) {
            cancel(context, workflowId)
            return@withContext
        }
        workManager.cancelAllWorkByTag(workflowTimeTag(workflowId)).result.get()
        if (record == null || !approvalRepository.isApprovedAndCurrent(workflowId)) {
            cancel(context, workflowId)
            return@withContext
        }
        val flow = runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull() ?: return@withContext
        flow.nodes.filter { it.type == AutomationBlockType.TIME_OF_DAY }.forEach { node ->
            scheduleTimeTrigger(context, workflowId, node.id, node.config)
        }
    }

    /**
     * Restore missing schedules without cancelling already-pending alarms. This avoids
     * restarting a valid countdown whenever the user opens EVOLVE near its firing time.
     */
    suspend fun syncAllTimeTriggers(
        context: Context,
        approvalRepository: WorkflowApprovalRepository
    ) = withContext(Dispatchers.IO) {
        val database = EvolveDatabase.getInstance(context)
        val records = database.workflowDao().observeAll().first()
        val workManager = WorkManager.getInstance(context)
        if (!WorkflowExecutionSettings.isEnabled(context)) {
            records.forEach { cancel(context, it.id) }
            return@withContext
        }
        records.forEach { record ->
            if (!approvalRepository.isApprovedAndCurrent(record.id)) {
                cancel(context, record.id)
            } else {
                val flow = runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull()
                flow?.nodes?.filter { it.type == AutomationBlockType.TIME_OF_DAY }?.forEach { node ->
                    val infos = workManager.getWorkInfosForUniqueWork(timeTriggerName(record.id, node.id)).get()
                    val pending = infos.any {
                        it.state == WorkInfo.State.ENQUEUED ||
                            it.state == WorkInfo.State.RUNNING ||
                            it.state == WorkInfo.State.BLOCKED
                    }
                    if (!pending) scheduleTimeTrigger(context, record.id, node.id, node.config)
                }
            }
        }
    }

    fun cancelTimeTriggers(context: Context, workflowId: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(workflowTimeTag(workflowId))
    }

    fun cancel(context: Context, workflowId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-events")
        // Clear any one-shot queue created by earlier app versions.
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-once")
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-periodic")
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-daily")
        cancelTimeTriggers(context, workflowId)
    }

    private fun uniqueName(workflowId: String) = "maino-evolve-workflow-$workflowId"
}

class WorkflowExecutionWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val workflowId = inputData.getString(KEY_WORKFLOW_ID)
            ?: return@withContext Result.failure()
        val trigger = inputData.getString(KEY_TRIGGER) ?: "MANUAL"
        val database = EvolveDatabase.getInstance(applicationContext)
        // Resolve the latest persisted graph; WorkManager owns durable queue state.
        val record = database.workflowDao().observeAll().first().firstOrNull { it.id == workflowId }
            ?: return@withContext Result.failure()

        // Revalidate persisted approval against the current saved graph on every
        // worker invocation. Live execution remains release-disabled until the
        // runtime's full instrumentation and permission audit is complete.
        val approvalRepository = WorkflowApprovalRepository(database)
        val explicitlyApproved = approvalRepository.isApprovedAndCurrent(record.id)
        if (trigger == "TIME_OF_DAY") {
            val timeTriggerId = inputData.getString(KEY_TIME_TRIGGER_ID)
            if (timeTriggerId != null) {
                val currentFlow = runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull()
                val timeNode = currentFlow?.nodes?.firstOrNull {
                    it.id == timeTriggerId && it.type == AutomationBlockType.TIME_OF_DAY
                }
                if (explicitlyApproved && timeNode != null) {
                    // Queue the next occurrence before this attempt is admitted/executed.
                    WorkflowScheduler.scheduleTimeTrigger(applicationContext, record.id, timeNode.id, timeNode.config, append = true)
                } else {
                    WorkflowScheduler.cancel(applicationContext, record.id)
                }
            } else if (explicitlyApproved) {
                // Backward compatibility for older daily schedules created before per-trigger scheduling.
                inputData.getString(KEY_TIME_OF_DAY)?.takeIf { it.isNotBlank() }?.let { scheduledTime ->
                    runCatching { WorkflowScheduler.scheduleDaily(applicationContext, record.id, scheduledTime) }
                }
            } else {
                WorkflowScheduler.cancel(applicationContext, record.id)
            }
        }
        val dao = database.workflowExecutionDao()
        val reservedAt = System.currentTimeMillis()
        val reservationId = UUID.randomUUID().toString()
        val reservation = database.withTransaction {
            val throttleReason = if (trigger == "MANUAL") {
                null
            } else {
                val windowStart = reservedAt - WorkflowExecutionAdmission.AUTOMATIC_WINDOW_MILLIS
                val perWorkflow = dao.countAutomaticAttemptsForWorkflowSince(record.id, windowStart)
                val global = dao.countAutomaticAttemptsSince(windowStart)
                WorkflowExecutionAdmission.automaticThrottleReason(perWorkflow, global)
            }
            if (throttleReason != null) {
                dao.insert(
                    WorkflowExecutionRecord(
                        id = reservationId,
                        workflowId = record.id,
                        workflowName = record.name,
                        trigger = trigger,
                        startedAt = reservedAt,
                        finishedAt = reservedAt,
                        completed = false,
                        trace = "THROTTLED: $throttleReason",
                        blockedReason = "THROTTLED"
                    )
                )
                throttleReason
            } else {
                // Reserve inside the same transaction as the count. Parallel workers
                // therefore see this attempt before admitting another automatic run.
                dao.insert(
                    WorkflowExecutionRecord(
                        id = reservationId,
                        workflowId = record.id,
                        workflowName = record.name,
                        trigger = trigger,
                        startedAt = reservedAt,
                        finishedAt = reservedAt,
                        completed = false,
                        trace = "RUNNING",
                        blockedReason = "RUNNING"
                    )
                )
                null
            }
        }
        if (reservation != null) return@withContext Result.failure()

        val admissionBlock = WorkflowExecutionAdmission.denialReason(
            liveExecutionEnabled = WorkflowExecutionSettings.isEnabled(applicationContext),
            explicitlyApproved = explicitlyApproved
        )
        if (admissionBlock != null) {
            dao.insert(
                WorkflowExecutionRecord(
                    id = reservationId,
                    workflowId = record.id,
                    workflowName = record.name,
                    trigger = trigger,
                    startedAt = reservedAt,
                    finishedAt = System.currentTimeMillis(),
                    completed = false,
                    trace = "BLOCKED: $admissionBlock",
                    blockedReason = admissionBlock
                )
            )
            return@withContext Result.failure()
        }

        executePersisted(
            record, trigger, database, approvalRepository,
            inputData.getString(KEY_TIME_TRIGGER_ID), reservationId, reservedAt
        )
    }

    private suspend fun executePersisted(
        record: WorkflowRecord,
        trigger: String,
        database: EvolveDatabase,
        approvalRepository: WorkflowApprovalRepository,
        triggerNodeId: String? = null,
        executionId: String,
        startedAt: Long
    ): Result {
        val runtimeTrigger = triggerNodeId ?: trigger
        val dao = database.workflowExecutionDao()
        val recoveredAt = System.currentTimeMillis()
        dao.findRunning().filter {
            it.workflowId == record.id && recoveredAt - it.startedAt > 5 * 60 * 1000L
        }.forEach { stale ->
            dao.insert(stale.copy(
                finishedAt = recoveredAt,
                trace = stale.trace + "\nINTERRUPTED: WorkManager resumed after an unfinished attempt.",
                blockedReason = "Interrupted before completion; execution recovered."
            ))
        }
        val flow = runCatching { AutomationFlowCodec.decode(record.steps) }.getOrElse { error ->
            persistFailure(record, trigger, startedAt, executionId,
                "Saved workflow could not be decoded: ${error.message}", database)
            return Result.failure()
        }
        val androidDispatcher = AndroidWorkflowActionDispatcher(applicationContext) { message ->
            runBlocking(Dispatchers.IO) {
                EventRepository(database.eventDao()).record("WORKFLOW_ACTION", "WorkflowRuntime", message)
            }
        }
        val guardedDispatcher = ApprovalRevalidatingActionDispatcher(
            isApprovalCurrent = {
                runBlocking(Dispatchers.IO) {
                    approvalRepository.isApprovedAndCurrent(record.id)
                }
            },
            delegate = androidDispatcher
        )
        val deviceConditionEvaluator = AndroidDeviceConditionEvaluator(applicationContext)
        val runtime = AutomationFlowRuntime(
            actionDispatcher = guardedDispatcher,
            conditionEvaluator = deviceConditionEvaluator
        )
        val nexFlowAdapter = NexFlowGraphRuntimeAdapter()
        val result = runCatching {
            if (nexFlowAdapter.supports(flow, runtimeTrigger)) {
                nexFlowAdapter.execute(
                    flow = flow,
                    trigger = runtimeTrigger,
                    dispatcher = guardedDispatcher,
                    globalVariables = flow.variables.filterKeys { it.startsWith("g:") }
                        .mapKeys { it.key.removePrefix("g:") },
                    isApprovalCurrent = {
                        runBlocking(Dispatchers.IO) {
                            approvalRepository.isApprovedAndCurrent(record.id)
                        }
                    },
                    conditionEvaluator = deviceConditionEvaluator
                )
            } else {
                runtime.execute(flow, runtimeTrigger, flow.variables)
            }
        }.getOrElse { error ->
            persistFailure(record, trigger, startedAt, executionId,
                "Runtime exception: ${error.message}", database)
            return Result.retry()
        }
        val finishedAt = System.currentTimeMillis()
        dao.insert(WorkflowExecutionRecord(
            id = executionId,
            workflowId = record.id,
            workflowName = record.name,
            trigger = trigger,
            startedAt = startedAt,
            finishedAt = finishedAt,
            completed = result.completed,
            trace = result.trace.joinToString("\n").take(30_000),
            blockedReason = result.blockedReason.orEmpty().take(2_000)
        ))
        return if (result.completed) Result.success() else Result.failure()
    }

    private suspend fun persistFailure(
        record: WorkflowRecord,
        trigger: String,
        startedAt: Long,
        executionId: String,
        reason: String,
        database: EvolveDatabase
    ) {
        val now = System.currentTimeMillis()
        database.workflowExecutionDao().insert(
            WorkflowExecutionRecord(
                id = executionId,
                workflowId = record.id,
                workflowName = record.name,
                trigger = trigger,
                startedAt = startedAt,
                finishedAt = now,
                completed = false,
                trace = "BLOCKED: $reason",
                blockedReason = reason.take(2_000)
            )
        )
    }

    companion object {
        const val KEY_WORKFLOW_ID = "workflow_id"
        const val KEY_TRIGGER = "trigger"
        const val KEY_TIME_OF_DAY = "time_of_day"
        const val KEY_TIME_TRIGGER_ID = "time_trigger_id"
    }
}
