package com.maino.evolve.engine

import java.util.UUID

enum class WorkflowFiberKind { ROOT, SUBROUTINE, FORK }
enum class WorkflowFiberStatus { RUNNING, WAITING_FOR_CHILD, READY, COMPLETED, FAILED, CANCELLED }

data class WorkflowFiberSnapshot(
    val id: String,
    val parentId: String?,
    val kind: WorkflowFiberKind,
    val status: WorkflowFiberStatus,
    val variables: Map<String, String>,
    val stopWithParent: Boolean,
    val returnedVariableNames: Set<String>,
    val childIds: Set<String>,
    val currentNodeId: String? = null,
    val failure: String? = null
)

/**
 * In-memory lifecycle coordinator for independent workflow fibers.
 *
 * Each child receives a copy of its parent's variable environment. A subroutine
 * suspends its caller and copies back only explicitly selected variables when it
 * completes. A fork leaves its parent running and never implicitly merges state.
 * This class deliberately performs no Android actions and is not a persistence layer.
 */
class WorkflowFiberCoordinator(
    rootId: String = UUID.randomUUID().toString(),
    initialVariables: Map<String, String> = emptyMap()
) {
    private data class Fiber(
        val id: String,
        val parentId: String?,
        val kind: WorkflowFiberKind,
        var status: WorkflowFiberStatus,
        val variables: MutableMap<String, String>,
        val stopWithParent: Boolean,
        val returnedVariableNames: Set<String>,
        val childIds: MutableSet<String> = linkedSetOf(),
        var currentNodeId: String? = null,
        var failure: String? = null
    )

    private val fibers = linkedMapOf<String, Fiber>()

    init {
        require(rootId.isNotBlank())
        fibers[rootId] = Fiber(
            id = rootId,
            parentId = null,
            kind = WorkflowFiberKind.ROOT,
            status = WorkflowFiberStatus.RUNNING,
            variables = initialVariables.toMutableMap(),
            stopWithParent = false,
            returnedVariableNames = emptySet()
        )
    }

    val rootFiberId: String
        get() = fibers.values.first { it.kind == WorkflowFiberKind.ROOT }.id

    @Synchronized
    fun startSubroutine(
        parentId: String,
        childId: String = UUID.randomUUID().toString(),
        returnedVariableNames: Set<String> = emptySet(),
        entryNodeId: String? = null
    ): WorkflowFiberSnapshot {
        val parent = requireFiber(parentId)
        require(parent.status == WorkflowFiberStatus.RUNNING) { "Subroutine caller must be running." }
        val child = createChild(parent, childId, WorkflowFiberKind.SUBROUTINE, true, returnedVariableNames, entryNodeId)
        parent.status = WorkflowFiberStatus.WAITING_FOR_CHILD
        return child.snapshot()
    }

    @Synchronized
    fun startFork(
        parentId: String,
        childId: String = UUID.randomUUID().toString(),
        stopWithParent: Boolean = true,
        entryNodeId: String? = null
    ): WorkflowFiberSnapshot {
        val parent = requireFiber(parentId)
        require(parent.status == WorkflowFiberStatus.RUNNING) { "Fork parent must be running." }
        return createChild(parent, childId, WorkflowFiberKind.FORK, stopWithParent, emptySet(), entryNodeId).snapshot()
    }

    /** Records the graph program counter for this fiber without sharing it with siblings. */
    @Synchronized
    fun moveToNode(fiberId: String, nodeId: String?) {
        require(nodeId == null || nodeId.isNotBlank()) { "Current node ID cannot be blank." }
        val fiber = requireFiber(fiberId)
        require(fiber.status == WorkflowFiberStatus.RUNNING || fiber.status == WorkflowFiberStatus.READY) {
            "A waiting or terminal fiber cannot move its execution cursor."
        }
        fiber.currentNodeId = nodeId
    }

    /** Resumes a caller after its subroutine has joined, or a fiber paused by the coordinator. */
    @Synchronized
    fun resume(fiberId: String): WorkflowFiberSnapshot {
        val fiber = requireFiber(fiberId)
        require(fiber.status == WorkflowFiberStatus.READY) {
            "Only a ready fiber can resume."
        }
        fiber.status = WorkflowFiberStatus.RUNNING
        return fiber.snapshot()
    }

    @Synchronized
    fun updateVariable(fiberId: String, name: String, value: String) {
        require(name.isNotBlank()) { "Variable name cannot be blank." }
        val fiber = requireFiber(fiberId)
        require(fiber.status == WorkflowFiberStatus.RUNNING || fiber.status == WorkflowFiberStatus.READY) {
            "Variables cannot be changed on a terminal or waiting fiber."
        }
        val existing = fiber.variables.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
        fiber.variables[existing] = value
    }

    @Synchronized
    fun complete(fiberId: String): WorkflowFiberSnapshot {
        val fiber = requireFiber(fiberId)
        require(fiber.status == WorkflowFiberStatus.RUNNING || fiber.status == WorkflowFiberStatus.READY) {
            "Only an active fiber can complete."
        }
        fiber.status = WorkflowFiberStatus.COMPLETED
        // A parent finishing ends every attached child configured to stop with it.
        cancelChildrenWithParent(fiber)
        fiber.parentId?.let { parentId ->
            val parent = requireFiber(parentId)
            if (fiber.kind == WorkflowFiberKind.SUBROUTINE && parent.status == WorkflowFiberStatus.WAITING_FOR_CHILD) {
                fiber.returnedVariableNames.forEach { name ->
                    fiber.variables.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.let { returned ->
                        val targetName = parent.variables.keys.firstOrNull { it.equals(returned.key, ignoreCase = true) }
                            ?: returned.key
                        parent.variables[targetName] = returned.value
                    }
                }
                parent.status = WorkflowFiberStatus.READY
            }
        }
        return fiber.snapshot()
    }

    @Synchronized
    fun fail(fiberId: String, reason: String): WorkflowFiberSnapshot {
        require(reason.isNotBlank())
        val fiber = requireFiber(fiberId)
        require(fiber.status == WorkflowFiberStatus.RUNNING || fiber.status == WorkflowFiberStatus.READY) {
            "Only an active fiber can fail."
        }
        fiber.status = WorkflowFiberStatus.FAILED
        fiber.failure = reason
        // Do not leave attached fork fibers running after their parent has failed.
        cancelChildrenWithParent(fiber)
        propagateSubroutineFailure(fiber, reason)
        return fiber.snapshot()
    }

    /** Stops a different fiber, matching Automate's Fiber stop targeting semantics. */
    @Synchronized
    fun stop(requesterId: String, targetId: String): WorkflowFiberSnapshot {
        require(requesterId != targetId) { "Fiber stop must target a different fiber." }
        requireFiber(requesterId)
        val target = requireFiber(targetId)
        cancel(target)
        return target.snapshot()
    }

    /** Returns runnable fibers in deterministic creation order for a cooperative scheduler. */
    @Synchronized
    fun runnableFibers(): List<WorkflowFiberSnapshot> =
        fibers.values.filter { it.status == WorkflowFiberStatus.RUNNING }.map { it.snapshot() }

    /** True while any fiber can still run, resume, or is waiting for a child join. */
    @Synchronized
    fun hasUnfinishedFibers(): Boolean =
        fibers.values.any { it.status in setOf(
            WorkflowFiberStatus.RUNNING,
            WorkflowFiberStatus.READY,
            WorkflowFiberStatus.WAITING_FOR_CHILD
        ) }

    @Synchronized
    fun snapshot(fiberId: String): WorkflowFiberSnapshot = requireFiber(fiberId).snapshot()

    @Synchronized
    fun snapshots(): List<WorkflowFiberSnapshot> = fibers.values.map { it.snapshot() }

    private fun createChild(
        parent: Fiber,
        childId: String,
        kind: WorkflowFiberKind,
        stopWithParent: Boolean,
        returnedNames: Set<String>,
        entryNodeId: String?
    ): Fiber {
        require(childId.isNotBlank() && childId !in fibers) { "Fiber ID must be unique and non-blank." }
        require(entryNodeId == null || entryNodeId.isNotBlank()) { "Entry node ID cannot be blank." }
        val child = Fiber(
            id = childId,
            parentId = parent.id,
            kind = kind,
            status = WorkflowFiberStatus.RUNNING,
            variables = parent.variables.toMutableMap(),
            stopWithParent = stopWithParent,
            returnedVariableNames = returnedNames.toSet(),
            currentNodeId = entryNodeId
        )
        fibers[childId] = child
        parent.childIds += childId
        return child
    }

    /**
     * A failed nested subroutine must fail each suspended subroutine caller up
     * to the root. Otherwise an intermediate caller becomes FAILED while its
     * own caller remains WAITING_FOR_CHILD forever.
     */
    private fun propagateSubroutineFailure(failedChild: Fiber, reason: String) {
        if (failedChild.kind != WorkflowFiberKind.SUBROUTINE) return
        val parent = failedChild.parentId?.let(::requireFiber) ?: return
        if (parent.status != WorkflowFiberStatus.WAITING_FOR_CHILD) return

        val propagatedReason = "Subroutine fiber failed: $reason"
        parent.status = WorkflowFiberStatus.FAILED
        parent.failure = propagatedReason
        cancelChildrenWithParent(parent)
        propagateSubroutineFailure(parent, propagatedReason)
    }

    private fun cancelChildrenWithParent(parent: Fiber) {
        parent.childIds.mapNotNull(fibers::get).filter { it.stopWithParent }.forEach(::cancel)
    }

    private fun cancel(fiber: Fiber) {
        if (fiber.status in setOf(WorkflowFiberStatus.COMPLETED, WorkflowFiberStatus.FAILED, WorkflowFiberStatus.CANCELLED)) return
        cancelChildrenWithParent(fiber)
        fiber.status = WorkflowFiberStatus.CANCELLED
        fiber.failure = null
        fiber.parentId?.let { parentId ->
            val parent = requireFiber(parentId)
            if (fiber.kind == WorkflowFiberKind.SUBROUTINE && parent.status == WorkflowFiberStatus.WAITING_FOR_CHILD) {
                parent.status = WorkflowFiberStatus.READY
            }
        }
    }

    private fun requireFiber(id: String): Fiber =
        fibers[id] ?: throw IllegalArgumentException("Unknown workflow fiber: $id")

    private fun Fiber.snapshot() = WorkflowFiberSnapshot(
        id, parentId, kind, status, variables.toMap(), stopWithParent,
        returnedVariableNames.toSet(), childIds.toSet(), currentNodeId, failure
    )
}
