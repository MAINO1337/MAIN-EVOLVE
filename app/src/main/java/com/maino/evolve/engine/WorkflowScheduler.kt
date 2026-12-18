package com.maino.evolve.engine

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Data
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
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueName(workflowId) + "-once", ExistingWorkPolicy.KEEP, request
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

    fun cancel(context: Context, workflowId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-once")
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-periodic")
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(workflowId) + "-daily")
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

        // Keep the next local-time occurrence queued even while execution is
        // blocked by approval or release policy. Scheduling itself performs no
        // Android action and must not silently stop after a denied occurrence.
        if (trigger == "TIME_OF_DAY") {
            inputData.getString(KEY_TIME_OF_DAY)?.takeIf { it.isNotBlank() }?.let { scheduledTime ->
                runCatching { WorkflowScheduler.scheduleDaily(applicationContext, record.id, scheduledTime) }
            }
        }

        // Revalidate persisted approval against the current saved graph on every
        // worker invocation. Live execution remains release-disabled until the
        // runtime's full instrumentation and permission audit is complete.
        val approvalRepository = WorkflowApprovalRepository(
            database.workflowDao(),
            database.workflowApprovalDao()
        )
        val explicitlyApproved = approvalRepository.isApprovedAndCurrent(record.id)
        val admissionBlock = WorkflowExecutionAdmission.denialReason(
            liveExecutionEnabled = false,
            explicitlyApproved = explicitlyApproved
        )
        if (admissionBlock != null) {
            val blockedAt = System.currentTimeMillis()
            val executionId = UUID.randomUUID().toString()
            database.workflowExecutionDao().insert(
                WorkflowExecutionRecord(
                    id = executionId,
                    workflowId = record.id,
                    workflowName = record.name,
                    trigger = trigger,
                    startedAt = blockedAt,
                    finishedAt = blockedAt,
                    completed = false,
                    trace = "BLOCKED: $admissionBlock",
                    blockedReason = admissionBlock
                )
            )
            return@withContext Result.failure()
        }

        executePersisted(record, trigger, database, approvalRepository)
    }

    private suspend fun executePersisted(
        record: WorkflowRecord,
        trigger: String,
        database: EvolveDatabase,
        approvalRepository: WorkflowApprovalRepository
    ): Result {
        val startedAt = System.currentTimeMillis()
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
        val executionId = UUID.randomUUID().toString()
        dao.insert(WorkflowExecutionRecord(
            id = executionId,
            workflowId = record.id,
            workflowName = record.name,
            trigger = trigger,
            startedAt = startedAt,
            finishedAt = startedAt,
            completed = false,
            trace = "RUNNING",
            blockedReason = "RUNNING"
        ))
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
        val runtime = AutomationFlowRuntime(
            actionDispatcher = guardedDispatcher,
            conditionEvaluator = AndroidDeviceConditionEvaluator(applicationContext)
        )
        val result = runCatching { runtime.execute(flow, trigger, flow.variables) }.getOrElse { error ->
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
    }
}
