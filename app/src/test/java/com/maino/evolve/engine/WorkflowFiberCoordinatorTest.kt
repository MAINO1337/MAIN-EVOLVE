package com.maino.evolve.engine

import org.junit.Assert.*
import org.junit.Test

class WorkflowFiberCoordinatorTest {
    @Test fun subroutineClonesVariablesAndReturnsOnlyRequestedNames() {
        val coordinator = WorkflowFiberCoordinator("root", mapOf("Mode" to "safe", "count" to "1"))
        val child = coordinator.startSubroutine("root", "sub", setOf("COUNT"))
        assertEquals(WorkflowFiberStatus.WAITING_FOR_CHILD, coordinator.snapshot("root").status)
        coordinator.updateVariable("sub", "count", "2")
        coordinator.updateVariable("sub", "privateValue", "child-only")
        assertEquals("1", coordinator.snapshot("root").variables["count"])
        coordinator.complete("sub")
        val parent = coordinator.snapshot("root")
        assertEquals(WorkflowFiberStatus.READY, parent.status)
        assertEquals("2", parent.variables["count"])
        assertFalse(parent.variables.containsKey("privateValue"))
        assertEquals(WorkflowFiberKind.SUBROUTINE, child.kind)
    }

    @Test fun callerCanResumeAndInvokeAnotherSubroutineAfterJoin() {
        val coordinator = WorkflowFiberCoordinator("root", mapOf("value" to "0"))
        val first = coordinator.startSubroutine("root", "first", setOf("value"))
        coordinator.updateVariable(first.id, "value", "1")
        coordinator.complete(first.id)
        assertEquals(WorkflowFiberStatus.READY, coordinator.snapshot("root").status)

        coordinator.resume("root")
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot("root").status)
        val second = coordinator.startSubroutine("root", "second", setOf("value"))
        coordinator.updateVariable(second.id, "value", "2")
        coordinator.complete(second.id)
        coordinator.resume("root")
        assertEquals("2", coordinator.snapshot("root").variables["value"])
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot("root").status)
    }

    @Test fun waitingCallerCannotResumeBeforeSubroutineJoins() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.startSubroutine("root", "sub")
        try {
            coordinator.resume("root")
            fail("A caller must not resume while its child is still running.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("ready"))
        }
    }

    @Test fun forkRunsIndependentlyAndDoesNotMergeVariables() {
        val coordinator = WorkflowFiberCoordinator("root", mapOf("state" to "parent"))
        val child = coordinator.startFork("root", "fork")
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot("root").status)
        coordinator.updateVariable(child.id, "state", "child")
        coordinator.complete(child.id)
        assertEquals("parent", coordinator.snapshot("root").variables["state"])
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot("root").status)
    }

    @Test fun subroutineFailurePropagatesToWaitingCallerButForkFailureIsIsolated() {
        val coordinator = WorkflowFiberCoordinator("root")
        val subroutine = coordinator.startSubroutine("root", "sub")
        coordinator.fail(subroutine.id, "subroutine error")
        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("root").status)

        val forkCoordinator = WorkflowFiberCoordinator("root2")
        val fork = forkCoordinator.startFork("root2", "fork")
        forkCoordinator.fail(fork.id, "fork error")
        assertEquals(WorkflowFiberStatus.RUNNING, forkCoordinator.snapshot("root2").status)
        assertEquals(WorkflowFiberStatus.FAILED, forkCoordinator.snapshot("fork").status)
    }

    @Test fun stoppingParentCancelsOnlyChildrenConfiguredToStopWithParent() {
        val coordinator = WorkflowFiberCoordinator("root")
        val stoppedChild = coordinator.startFork("root", "stopped", stopWithParent = true)
        val independentChild = coordinator.startFork("root", "independent", stopWithParent = false)
        coordinator.stop("stopped", "root")
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot(stoppedChild.id).status)
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot(independentChild.id).status)
    }

    @Test fun fiberStopCannotTargetTheRequestingFiber() {
        val coordinator = WorkflowFiberCoordinator("root")
        try {
            coordinator.stop("root", "root")
            fail("Stopping the current fiber must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("different"))
        }
    }

    @Test fun completingParentCancelsAttachedForksButPreservesDetachedForks() {
        val coordinator = WorkflowFiberCoordinator("root")
        val attached = coordinator.startFork("root", "attached", stopWithParent = true)
        val detached = coordinator.startFork("root", "detached", stopWithParent = false)

        coordinator.complete("root")

        assertEquals(WorkflowFiberStatus.COMPLETED, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot(attached.id).status)
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot(detached.id).status)
    }

    @Test fun failingParentCancelsAttachedForks() {
        val coordinator = WorkflowFiberCoordinator("root")
        val attached = coordinator.startFork("root", "attached", stopWithParent = true)
        val detached = coordinator.startFork("root", "detached", stopWithParent = false)

        coordinator.fail("root", "root failure")

        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot(attached.id).status)
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot(detached.id).status)
    }

    @Test fun subroutineFailureAlsoCancelsParentAttachedForks() {
        val coordinator = WorkflowFiberCoordinator("root")
        val attached = coordinator.startFork("root", "attached", stopWithParent = true)
        coordinator.startSubroutine("root", "sub")

        coordinator.fail("sub", "subroutine failure")

        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot(attached.id).status)
    }

    @Test fun nestedSubroutineFailurePropagatesThroughEveryWaitingCaller() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.startSubroutine("root", "outer")
        coordinator.startSubroutine("outer", "inner")

        coordinator.fail("inner", "deep failure")

        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("inner").status)
        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("outer").status)
        assertEquals(WorkflowFiberStatus.FAILED, coordinator.snapshot("root").status)
        assertTrue(coordinator.snapshot("outer").failure.orEmpty().contains("deep failure"))
        assertTrue(coordinator.snapshot("root").failure.orEmpty().contains("deep failure"))
    }

    @Test fun duplicateFiberIdsAreRejected() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.startFork("root", "child")
        try {
            coordinator.startFork("root", "child")
            fail("Duplicate fiber IDs must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unique"))
        }
    }

    @Test fun completingSubroutineCancelsItsAttachedForksAndPreservesDetachedForks() {
        val coordinator = WorkflowFiberCoordinator("root")
        val subroutine = coordinator.startSubroutine("root", "sub")
        val attached = coordinator.startFork("sub", "attached", stopWithParent = true)
        val detached = coordinator.startFork("sub", "detached", stopWithParent = false)

        coordinator.complete("sub")

        assertEquals(WorkflowFiberStatus.READY, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot(attached.id).status)
        assertEquals(WorkflowFiberStatus.RUNNING, coordinator.snapshot(detached.id).status)
        assertEquals(WorkflowFiberStatus.COMPLETED, coordinator.snapshot(subroutine.id).status)
    }

    @Test fun stoppingSubroutineWakesItsWaitingCallerWithoutReturningVariables() {
        val coordinator = WorkflowFiberCoordinator("root", mapOf("result" to "original"))
        val subroutine = coordinator.startSubroutine("root", "sub", setOf("result"))
        coordinator.updateVariable("sub", "result", "uncommitted")

        coordinator.stop("root", subroutine.id)

        assertEquals(WorkflowFiberStatus.READY, coordinator.snapshot("root").status)
        assertEquals(WorkflowFiberStatus.CANCELLED, coordinator.snapshot("sub").status)
        assertEquals("original", coordinator.snapshot("root").variables["result"])
    }

    @Test fun runnableFibersAreReturnedInCreationOrderAndExcludeWaitingOrTerminalFibers() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.startFork("root", "first")
        coordinator.startFork("root", "second")
        coordinator.startSubroutine("root", "subroutine")
        assertEquals(listOf("first", "second", "subroutine"), coordinator.runnableFibers().map { it.id })
        assertTrue(coordinator.hasUnfinishedFibers())

        coordinator.complete("first")
        assertEquals(listOf("second", "subroutine"), coordinator.runnableFibers().map { it.id })
        coordinator.complete("subroutine")
        coordinator.resume("root")
        assertEquals(listOf("root", "second"), coordinator.runnableFibers().map { it.id })
        coordinator.complete("second")
        assertEquals(listOf("root"), coordinator.runnableFibers().map { it.id })
        coordinator.complete("root")
        assertFalse(coordinator.hasUnfinishedFibers())
    }

    @Test fun detachedForkKeepsExecutionUnfinishedAfterRootCompletes() {
        val coordinator = WorkflowFiberCoordinator("root")
        val detached = coordinator.startFork("root", "detached", stopWithParent = false)
        coordinator.complete("root")

        assertTrue(coordinator.hasUnfinishedFibers())
        assertEquals(listOf(detached.id), coordinator.runnableFibers().map { it.id })
        coordinator.complete(detached.id)
        assertFalse(coordinator.hasUnfinishedFibers())
    }

    @Test fun eachFiberMaintainsItsOwnExecutionCursor() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.moveToNode("root", "root-trigger")
        val fork = coordinator.startFork("root", "fork")
        coordinator.moveToNode("fork", "fork-action")

        assertEquals("root-trigger", coordinator.snapshot("root").currentNodeId)
        assertEquals("fork-action", coordinator.snapshot("fork").currentNodeId)
    }

    @Test fun waitingFiberCannotAdvanceItsExecutionCursor() {
        val coordinator = WorkflowFiberCoordinator("root")
        coordinator.startSubroutine("root", "sub")
        try {
            coordinator.moveToNode("root", "next")
            fail("A waiting caller must not advance its execution cursor.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("waiting or terminal"))
        }
    }

    @Test fun childFibersStartAtTheirOwnGraphEntryNodes() {
        val coordinator = WorkflowFiberCoordinator("root")
        val subroutine = coordinator.startSubroutine("root", "sub", entryNodeId = "sub-entry")
        assertEquals("sub-entry", subroutine.currentNodeId)
        coordinator.complete("sub")
        coordinator.resume("root")

        val fork = coordinator.startFork("root", "fork", entryNodeId = "fork-entry")
        assertEquals("fork-entry", fork.currentNodeId)
        assertEquals(null, coordinator.snapshot("root").currentNodeId)
    }

    @Test fun childFiberRejectsBlankEntryNodeId() {
        val coordinator = WorkflowFiberCoordinator("root")
        try {
            coordinator.startFork("root", "fork", entryNodeId = " ")
            fail("Blank entry node IDs must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Entry node ID"))
        }
    }
}
