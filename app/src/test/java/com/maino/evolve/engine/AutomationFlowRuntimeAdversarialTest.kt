package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adversarial tests for execution limits, cancellation, dispatch isolation and failure containment. */
class AutomationFlowRuntimeAdversarialTest {
    @Test
    fun stepBudgetStopsAValidButPathologicalLoopAtTheExactLimit() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "100"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val graph = AutomationFlow(
            name = "Budget exhaustion",
            nodes = listOf(trigger, loop, end),
            connections = listOf(
                AutomationConnection(trigger.id, toNodeId = loop.id),
                AutomationConnection(loop.id, "NEXT", loop.id),
                AutomationConnection(loop.id, "ERROR", end.id)
            )
        )

        val result = runtime(maxSteps = 7).execute(graph, "MANUAL")

        assertFalse(result.completed)
        assertEquals(7, result.stepsExecuted)
        assertTrue(result.blockedReason.orEmpty().contains("Maximum step budget"))
        assertFalse(result.trace.any { it == "FLOW END" })
    }

    @Test
    fun waitCancellationPropagatesAndNeverContinuesToFollowingAction() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val wait = AutomationNode(type = AutomationBlockType.WAIT, config = mapOf("durationMs" to "50000"))
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val dispatched = AtomicInteger()
        val job = async(start = CoroutineStart.UNDISPATCHED) {
            runtime { _, _ -> dispatched.incrementAndGet(); RuntimeActionResult(true, "unexpected") }
                .execute(flow(trigger, wait, log, end), "MANUAL")
        }

        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals("Cancellation must prevent every later action.", 0, dispatched.get())
    }

    @Test
    fun dispatcherCancellationIsNeverConvertedIntoABlockedResult() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)

        val failure = runCatching {
            runtime { _, _ -> throw CancellationException("caller cancelled") }
                .execute(flow(trigger, log, end), "MANUAL")
        }.exceptionOrNull()

        assertTrue("CancellationException must propagate to the caller.", failure is CancellationException)
    }

    @Test
    fun dispatcherFailureIsContainedAndLaterNodesAreNotExecuted() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val first = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "fail"))
        val second = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "must-not-run"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val calls = mutableListOf<String>()
        val graph = flow(trigger, first, second, end)

        val result = runtime { node, _ ->
            calls += node.config["message"].orEmpty()
            if (node.id == first.id) throw IllegalStateException("injected dispatcher failure")
            RuntimeActionResult(true, "unexpected")
        }.execute(graph, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("injected dispatcher failure"))
        assertEquals(listOf("fail"), calls)
    }

    @Test
    fun unsuccessfulDispatchCannotFallThroughToTheNextAction() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val first = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val second = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val calls = AtomicInteger()

        val result = runtime { _, _ ->
            calls.incrementAndGet()
            RuntimeActionResult(false, "storage rejected event")
        }.execute(flow(trigger, first, second, end), "MANUAL")

        assertFalse(result.completed)
        assertEquals(1, calls.get())
        assertTrue(result.blockedReason.orEmpty().contains("storage rejected"))
    }

    @Test
    fun unapprovedActionFamiliesNeverReachTheInjectedDispatcher() = runBlocking {
        val forbidden = listOf(
            AutomationBlockType.ACTION,
            AutomationBlockType.SHOW_NOTIFICATION,
            AutomationBlockType.OPEN_APP,
            AutomationBlockType.HTTP_REQUEST
        )

        forbidden.forEach { type ->
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val action = AutomationNode(type = type, config = mapOf("url" to "https://example.invalid"))
            val end = AutomationNode(type = AutomationBlockType.END)
            val calls = AtomicInteger()

            val result = runtime { _, _ ->
                calls.incrementAndGet()
                RuntimeActionResult(true, "should never dispatch")
            }.execute(flow(trigger, action, end), "MANUAL")

            assertFalse("$type must fail closed.", result.completed)
            assertEquals("$type must not reach a provider without an execution contract.", 0, calls.get())
        }
    }

    @Test
    fun missingVariablesAndInvalidConditionsFailClosedBeforeSideEffects() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "derived", "value" to "$" + "{missing}")
        )
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "derived == true"))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val yesEnd = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.END)
        val graph = AutomationFlow(
            name = "Missing variable",
            nodes = listOf(trigger, set, branch, yes, yesEnd, no),
            connections = listOf(
                AutomationConnection(trigger.id, toNodeId = set.id),
                AutomationConnection(set.id, toNodeId = branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(yes.id, toNodeId = yesEnd.id),
                AutomationConnection(branch.id, "NO", no.id)
            )
        )
        val calls = AtomicInteger()

        val result = runtime { _, _ -> calls.incrementAndGet(); RuntimeActionResult(true, "unexpected") }
            .execute(graph, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("missing variable"))
        assertEquals(0, calls.get())
    }

    @Test
    fun malformedGraphIsRejectedBeforeAnyDispatcherInvocation() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val duplicate = AutomationNode(id = trigger.id, type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val calls = AtomicInteger()

        val result = runtime { _, _ -> calls.incrementAndGet(); RuntimeActionResult(true, "unexpected") }
            .execute(flow(trigger, duplicate, end), "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().isNotBlank())
        assertEquals(0, calls.get())
    }

    @Test
    fun sharedRuntimeExecutesConcurrentFlowsWithoutCrossContaminatingVariables() = runBlocking {
        val runtime = runtime { node, variables ->
            RuntimeActionResult(true, "${node.config["message"]}:${variables["runId"]}")
        }
        val results = (1..40).map { index ->
            async {
                val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
                val set = AutomationNode(
                    type = AutomationBlockType.SET_VARIABLE,
                    config = mapOf("name" to "runId", "value" to index.toString())
                )
                val log = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "run"))
                val end = AutomationNode(type = AutomationBlockType.END)
                runtime.execute(flow(trigger, set, log, end), "MANUAL")
            }
        }.awaitAll()

        assertEquals(40, results.size)
        results.forEachIndexed { index, result ->
            assertTrue("Concurrent run ${index + 1} should complete.", result.completed)
            assertEquals((index + 1).toString(), result.variables["runId"])
        }
    }

    private fun runtime(
        maxSteps: Int = 500,
        dispatch: suspend (AutomationNode, Map<String, String>) -> RuntimeActionResult = { _, _ ->
            RuntimeActionResult(false, "no dispatcher configured")
        }
    ) = AutomationFlowRuntime(
        actionDispatcher = AutomationRuntimeActionDispatcher(dispatch),
        maxSteps = maxSteps
    )

    private fun flow(vararg nodes: AutomationNode) = AutomationFlow(
        name = "Adversarial runtime fixture",
        nodes = nodes.toList(),
        connections = nodes.toList().zipWithNext().map { (from, to) ->
            AutomationConnection(from.id, toNodeId = to.id)
        }
    )
}
