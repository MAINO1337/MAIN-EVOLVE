package com.maino.evolve.engine

/** One cooperative scheduling quantum for a workflow fiber. */
sealed class WorkflowFiberStep {
    object Continue : WorkflowFiberStep()
    object Complete : WorkflowFiberStep()
    data class Fail(val reason: String) : WorkflowFiberStep()
}

data class WorkflowFiberScheduleResult(
    val completed: Boolean,
    val stepsExecuted: Int,
    val fibers: List<WorkflowFiberSnapshot>,
    val blockedReason: String? = null
)

/**
 * Deterministic round-robin scheduler for the lifecycle coordinator.
 *
 * A fiber receives one step per round. Child fibers created during a round become
 * runnable in the next round. READY subroutine callers are resumed automatically.
 * The step budget is shared by every fiber, including detached forks.
 */
class WorkflowFiberScheduler(private val maxSteps: Int = 500) {
    init { require(maxSteps in 1..5_000) }

    fun run(
        coordinator: WorkflowFiberCoordinator,
        step: (WorkflowFiberSnapshot, WorkflowFiberCoordinator) -> WorkflowFiberStep
    ): WorkflowFiberScheduleResult {
        var executed = 0
        while (coordinator.hasUnfinishedFibers()) {
            val ready = coordinator.snapshots().filter { it.status == WorkflowFiberStatus.READY }
            ready.forEach { coordinator.resume(it.id) }

            val runnable = coordinator.runnableFibers()
            if (runnable.isEmpty()) {
                return result(
                    coordinator, false, executed,
                    "Fiber scheduler deadlock: unfinished fibers exist but none are runnable."
                )
            }

            for (fiber in runnable) {
                if (executed >= maxSteps) {
                    return result(
                        coordinator, false, executed,
                        "Shared fiber step budget ($maxSteps) exhausted."
                    )
                }
                if (coordinator.snapshot(fiber.id).status != WorkflowFiberStatus.RUNNING) continue
                executed++
                val outcome = try {
                    step(coordinator.snapshot(fiber.id), coordinator)
                } catch (error: Exception) {
                    WorkflowFiberStep.Fail(error.message ?: error.javaClass.simpleName)
                }
                val latest = coordinator.snapshot(fiber.id)
                when (outcome) {
                    WorkflowFiberStep.Continue -> Unit
                    WorkflowFiberStep.Complete -> if (
                        latest.status == WorkflowFiberStatus.RUNNING ||
                        latest.status == WorkflowFiberStatus.READY
                    ) coordinator.complete(fiber.id)
                    is WorkflowFiberStep.Fail -> if (
                        latest.status == WorkflowFiberStatus.RUNNING ||
                        latest.status == WorkflowFiberStatus.READY
                    ) coordinator.fail(fiber.id, outcome.reason)
                }
            }
        }
        val snapshots = coordinator.snapshots()
        val failure = snapshots.firstOrNull { it.status == WorkflowFiberStatus.FAILED }
        return WorkflowFiberScheduleResult(
            completed = failure == null,
            stepsExecuted = executed,
            fibers = snapshots,
            blockedReason = failure?.let { "Fiber ${it.id} failed: ${it.failure.orEmpty()}" }
        )
    }

    private fun result(
        coordinator: WorkflowFiberCoordinator,
        completed: Boolean,
        steps: Int,
        reason: String
    ) = WorkflowFiberScheduleResult(completed, steps, coordinator.snapshots(), reason)
}
