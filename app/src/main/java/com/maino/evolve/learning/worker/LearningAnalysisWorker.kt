package com.maino.evolve.learning.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.learning.data.LearningAnalysisCoordinator

/** Periodically mines only locally stored events; it never performs device actions. */
class LearningAnalysisWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val database = EvolveDatabase.getInstance(applicationContext)
            val coordinator = LearningAnalysisCoordinator(
                database.eventDao(),
                database.learningProposalDao(),
                WorkflowRepository(database.workflowDao())
            )
            coordinator.analyseSince()
            coordinator.enforceRetention()
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val MAX_RETRIES = 4
    }
}
