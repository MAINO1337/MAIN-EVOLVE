package com.maino.evolve.engine

import com.nexflow.core.automation.execution.FlowRunScheduler
import com.nexflow.core.automation.execution.ScheduledRun
import com.nexflow.core.flowschema.FlowExecution
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexFlowRunSchedulerIntegrationTest {
    @Test fun serializesAccessibilitySessionsAcrossIndependentWorkflowRuns() = runBlocking {
        val scheduler = FlowRunScheduler()
        val execution = FlowExecution(queueTimeoutMs = 1_000, runTimeoutMs = 3_000, pauseExpiryMs = 3_000)
        val active = AtomicInteger()
        val maximumActive = AtomicInteger()

        val results = coroutineScope {
            val first = async {
                scheduler.run(execution, needsScreen = true) {
                    val now = active.incrementAndGet()
                    maximumActive.updateAndGet { old -> maxOf(old, now) }
                    delay(120)
                    active.decrementAndGet()
                    "first"
                }
            }
            delay(10)
            val second = async {
                scheduler.run(execution, needsScreen = true) {
                    val now = active.incrementAndGet()
                    maximumActive.updateAndGet { old -> maxOf(old, now) }
                    delay(60)
                    active.decrementAndGet()
                    "second"
                }
            }
            listOf(first.await(), second.await())
        }

        assertTrue(results.all { it is ScheduledRun.Finished })
        assertEquals(1, maximumActive.get())
    }

    @Test fun boundsRunDurationAndReturnsTimeoutInsteadOfHanging() = runBlocking {
        val result = FlowRunScheduler().run(
            execution = FlowExecution(queueTimeoutMs = 0, runTimeoutMs = 25, pauseExpiryMs = 1_000),
            needsScreen = false
        ) {
            delay(250)
            "unreachable"
        }
        assertEquals(ScheduledRun.RunTimedOut, result)
    }
}
