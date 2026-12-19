package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberSchedulerTest {
    @Test fun schedulesForksRoundRobinAndCompletesRootAndChildren() {
        val coordinator = WorkflowFiberCoordinator("root")
        val childOrder = mutableListOf<String>()
        val scheduler = WorkflowFiberScheduler(10)

        val result = scheduler.run(coordinator) { fiber, state ->
            childOrder += fiber.id
            if (fiber.id == "root" && fiber.childIds.isEmpty()) {
                state.startFork("root", "fork-a", stopWithParent = false)
                state.startFork("root", "fork-b", stopWithParent = false)
            }
            if (fiber.id == "root" || childOrder.count { it == fiber.id } >= 2) {
                WorkflowFiberStep.Complete
            } else WorkflowFiberStep.Continue
        }

        assertTrue(result.completed)
        assertEquals(listOf("root", "fork-a", "fork-b", "fork-a", "fork-b"), childOrder)
        assertEquals(WorkflowFiberStatus.COMPLETED, result.fibers.first { it.id == "root" }.status)
    }

    @Test fun resumesSubroutineCallerAfterChildCompletes() {
        val coordinator = WorkflowFiberCoordinator("root", mapOf("answer" to "0"))
        var childStarted = false
        val result = WorkflowFiberScheduler(10).run(coordinator) { fiber, state ->
            when (fiber.id) {
                "root" -> {
                    if (!childStarted) {
                        childStarted = true
                        state.startSubroutine("root", "sub", setOf("answer"))
                        WorkflowFiberStep.Continue
                    } else {
                        assertEquals("42", fiber.variables["answer"])
                        WorkflowFiberStep.Complete
                    }
                }
                "sub" -> {
                    state.updateVariable("sub", "answer", "42")
                    WorkflowFiberStep.Complete
                }
                else -> WorkflowFiberStep.Fail("Unexpected fiber.")
            }
        }

        assertTrue(result.completed)
        assertEquals("42", result.fibers.first { it.id == "root" }.variables["answer"])
        assertEquals(WorkflowFiberStatus.COMPLETED, result.fibers.first { it.id == "sub" }.status)
    }

    @Test fun detachedForkContinuesAfterRootCompletes() {
        val coordinator = WorkflowFiberCoordinator("root")
        var forkSteps = 0
        val result = WorkflowFiberScheduler(10).run(coordinator) { fiber, state ->
            when (fiber.id) {
                "root" -> {
                    if (fiber.childIds.isEmpty()) state.startFork("root", "detached", stopWithParent = false)
                    WorkflowFiberStep.Complete
                }
                "detached" -> {
                    forkSteps++
                    if (forkSteps == 2) WorkflowFiberStep.Complete else WorkflowFiberStep.Continue
                }
                else -> WorkflowFiberStep.Fail("Unexpected fiber.")
            }
        }

        assertTrue(result.completed)
        assertEquals(2, forkSteps)
        assertEquals(WorkflowFiberStatus.COMPLETED, result.fibers.first { it.id == "detached" }.status)
    }

    @Test fun forkFailureDoesNotCancelParentFiber() {
        val coordinator = WorkflowFiberCoordinator("root")
        var forkCreated = false
        val result = WorkflowFiberScheduler(10).run(coordinator) { fiber, state ->
            when (fiber.id) {
                "root" -> {
                    if (!forkCreated) {
                        forkCreated = true
                        state.startFork("root", "fork", stopWithParent = false)
                    }
                    WorkflowFiberStep.Complete
                }
                "fork" -> WorkflowFiberStep.Fail("isolated fork failure")
                else -> WorkflowFiberStep.Fail("Unexpected fiber.")
            }
        }

        assertFalse(result.completed)
        assertEquals(WorkflowFiberStatus.COMPLETED, result.fibers.first { it.id == "root" }.status)
        assertEquals(WorkflowFiberStatus.FAILED, result.fibers.first { it.id == "fork" }.status)
    }

    @Test fun allFibersShareOneStepBudget() {
        val coordinator = WorkflowFiberCoordinator("root")
        val result = WorkflowFiberScheduler(2).run(coordinator) { fiber, state ->
            if (fiber.id == "root" && fiber.childIds.isEmpty()) state.startFork("root", "fork")
            WorkflowFiberStep.Continue
        }

        assertFalse(result.completed)
        assertEquals(2, result.stepsExecuted)
        assertTrue(result.blockedReason.orEmpty().contains("Shared fiber step budget"))
    }

    @Test fun childFailureFailsSubroutineCallerAndReturnsBlockedResult() {
        val coordinator = WorkflowFiberCoordinator("root")
        var started = false
        val result = WorkflowFiberScheduler(10).run(coordinator) { fiber, state ->
            if (fiber.id == "root" && !started) {
                started = true
                state.startSubroutine("root", "sub")
                WorkflowFiberStep.Continue
            } else if (fiber.id == "sub") {
                WorkflowFiberStep.Fail("subroutine failed")
            } else WorkflowFiberStep.Complete
        }

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("subroutine failed"))
        assertEquals(WorkflowFiberStatus.FAILED, result.fibers.first { it.id == "root" }.status)
    }
}
