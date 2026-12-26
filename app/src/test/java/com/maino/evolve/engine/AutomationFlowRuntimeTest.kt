package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.AutomateFloBlockSummary
import com.maino.evolve.automation.AutomateFloNativeTranslator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AutomationFlowRuntimeTest {
    @Test fun executesLocalLogEventAndCompletes() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "hello"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val dispatched = mutableListOf<String>()
        val result = runtime { node, _ ->
            dispatched += node.config["message"].orEmpty()
            RuntimeActionResult(true, "stored locally")
        }.execute(flow(trigger, log, end), "MANUAL")
        assertTrue(result.completed)
        assertEquals(listOf("hello"), dispatched)
        assertEquals("FLOW END", result.trace.last())
    }

    @Test fun evaluatesBranchAndRunsOnlySelectedLocalAction() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "ready == true"))
        val yes = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "yes"))
        val no = AutomationNode(type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "no"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val graph = AutomationFlow("branch", "Branch", listOf(trigger, branch, yes, no, end), listOf(
            AutomationConnection(trigger.id, toNodeId = branch.id),
            AutomationConnection(branch.id, "YES", yes.id),
            AutomationConnection(branch.id, "NO", no.id),
            AutomationConnection(yes.id, toNodeId = end.id),
            AutomationConnection(no.id, toNodeId = end.id)
        ))
        val seen = mutableListOf<String>()
        val result = runtime { node, _ -> seen += node.config["message"].orEmpty(); RuntimeActionResult(true, "saved") }
            .execute(graph, "MANUAL", mapOf("ready" to "true"))
        assertTrue(result.completed)
        assertEquals(listOf("yes"), seen)
    }

    @Test fun setsVariablesAndUsesThemInLaterConditions() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val set = AutomationNode(type = AutomationBlockType.SET_VARIABLE, config = mapOf("name" to "ready", "value" to "true"))
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "ready == true"))
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val graph = AutomationFlow("vars", "Variables", listOf(trigger, set, branch, yes, no), listOf(
            AutomationConnection(trigger.id, toNodeId = set.id),
            AutomationConnection(set.id, toNodeId = branch.id),
            AutomationConnection(branch.id, "YES", yes.id),
            AutomationConnection(branch.id, "NO", no.id),
            AutomationConnection(no.id, toNodeId = yes.id)
        ))
        val result = runtime { _, _ -> throw AssertionError("Unexpected action") }.execute(graph, "MANUAL")
        assertTrue(result.completed)
        assertEquals("true", result.variables["ready"])
    }

    @Test fun boundedWaitIsExecutedAndFlowContinues() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val wait = AutomationNode(type = AutomationBlockType.WAIT, config = mapOf("durationMs" to "1"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val result = runtime { _, _ -> throw AssertionError("Unexpected action") }.execute(flow(trigger, wait, end), "MANUAL")
        assertTrue(result.completed)
        assertTrue(result.trace.any { it.startsWith("WAIT:") })
    }

    @Test fun blocksDeviceActionsWhenNoApprovedProviderExists() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val open = AutomationNode(type = AutomationBlockType.OPEN_APP, config = mapOf("packageName" to "com.example.app"))
        val end = AutomationNode(type = AutomationBlockType.END)
        var dispatched = false
        val result = runtime { _, _ ->
            dispatched = true
            RuntimeActionResult(true, "unexpected dispatch")
        }.execute(flow(trigger, open, end), "MANUAL")
        assertFalse(result.completed)
        assertFalse(dispatched)
        assertTrue(result.blockedReason.orEmpty().contains("OPEN_APP"))
    }

    @Test fun blocksOpaqueAndDelayUntilNodes() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val opaque = AutomationNode(type = AutomationBlockType.OPAQUE_IMPORTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val opaqueResult = runtime { _, _ -> throw AssertionError("Opaque nodes must not dispatch") }
            .execute(flow(trigger, opaque, end), "MANUAL")
        assertFalse(opaqueResult.completed)
        assertTrue(opaqueResult.blockedReason.orEmpty().contains("opaque"))

        val wait = AutomationNode(type = AutomationBlockType.DELAY_UNTIL)
        val delayResult = runtime { _, _ -> throw AssertionError("DELAY_UNTIL must not dispatch") }
            .execute(flow(trigger, wait, end), "MANUAL")
        assertFalse(delayResult.completed)
        assertTrue(delayResult.blockedReason.orEmpty().contains("DELAY_UNTIL"))
    }

    @Test fun routesDeviceConditionUsingExplicitRuntimeInputs() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val condition = AutomationNode(type = AutomationBlockType.CHECK_NETWORK)
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.END)
        val graph = AutomationFlow("network", "Network", listOf(trigger, condition, yes, no), listOf(
            AutomationConnection(trigger.id, toNodeId = condition.id),
            AutomationConnection(condition.id, "YES", yes.id),
            AutomationConnection(condition.id, "NO", no.id)
        ))
        val result = runtime { _, _ -> throw AssertionError("Unexpected action") }
            .execute(graph, "MANUAL", mapOf("networkAvailable" to "false"))
        assertTrue(result.completed)
        assertTrue(result.trace.contains("CONDITION CHECK_NETWORK=false"))
    }

    @Test fun boundedLoopUsesErrorExitAfterConfiguredIterations() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "2"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val graph = AutomationFlow("loop", "Loop", listOf(trigger, loop, end), listOf(
            AutomationConnection(trigger.id, toNodeId = loop.id),
            AutomationConnection(loop.id, "NEXT", loop.id),
            AutomationConnection(loop.id, "ERROR", end.id)
        ))
        val result = runtime { _, _ -> throw AssertionError("Unexpected action") }.execute(graph, "MANUAL")
        assertTrue(result.completed)
        assertTrue(result.trace.any { it.contains("LOOP VISIT 3 / 2") })
    }


    @Test fun genericTriggerAcceptsOnlyTheExplicitSchedulerInvocation() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val end = AutomationNode(type = AutomationBlockType.END)
        val result = runtime { _, _ -> throw AssertionError("No external action expected") }
            .execute(flow(trigger, end), "SCHEDULED")
        assertTrue(result.completed)
        assertTrue(result.trace.any { it.contains("TRIGGER MATCH") })
    }

    @Test fun rejectsTriggerMismatchBeforeDispatch() = runBlocking {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        var calls = 0
        val result = runtime { _, _ -> calls++; RuntimeActionResult(true, "unexpected") }
            .execute(flow(trigger, end), "WIFI_DISCONNECTED")
        assertFalse(result.completed)
        assertEquals(0, calls)
    }

    @Test fun executesTranslatedFloWifiBranchAndVariableBlocks() = runBlocking {
        val translated = AutomateFloNativeTranslator.translate(
            "Imported Wi-Fi decision",
            listOf(
                AutomateFloBlockSummary(11, 1072, "Flow beginning", 0, 0, emptyMap(), mapOf("onComplete" to 12)),
                AutomateFloBlockSummary(12, 1146, "Wi-Fi network connected?", 1, 0,
                    mapOf("ssid" to "Workshop"), mapOf("onPositive" to 13, "onNegative" to 14)),
                AutomateFloBlockSummary(13, 1012, "Variable set", 2, 0,
                    mapOf("variable" to "wifiMatch", "value" to "true"), emptyMap()),
                AutomateFloBlockSummary(14, 1012, "Variable set", 2, 1,
                    mapOf("variable" to "wifiMatch", "value" to "false"), emptyMap())
            ),
            sourceVersion = 114,
            originalBase64 = "YWJj"
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val yes = translated.flow.nodes.first { it.config["statementId"] == "13" }
        val no = translated.flow.nodes.first { it.config["statementId"] == "14" }
        val flow = translated.flow.copy(
            nodes = translated.flow.nodes + end,
            connections = translated.flow.connections + listOf(
                AutomationConnection(yes.id, toNodeId = end.id),
                AutomationConnection(no.id, toNodeId = end.id)
            )
        )
        val result = runtime { _, _ -> throw AssertionError("No external action expected") }
            .execute(flow, "MANUAL", mapOf("wifiSsid" to "Workshop"))
        assertTrue(result.completed)
        assertEquals("true", result.variables["wifiMatch"])
        assertTrue(result.trace.contains("CONDITION CHECK_WIFI_SSID=true"))
    }

    @Test fun executesSupportedBlocksFromTranslatedFloDraftAndKeepsOpaqueBlocksBlocked() = runBlocking {
        val translated = AutomateFloNativeTranslator.translate(
            "Imported delay and variable",
            listOf(
                AutomateFloBlockSummary(1, 1072, "Flow beginning", 0, 0, emptyMap(), mapOf("onComplete" to 2)),
                AutomateFloBlockSummary(2, 1046, "Delay", 1, 0, mapOf("durationSeconds" to "0.001"), mapOf("onComplete" to 3)),
                AutomateFloBlockSummary(3, 1012, "Variable set", 2, 0,
                    mapOf("variable" to "importedFlag", "value" to "true"), emptyMap())
            ),
            sourceVersion = 114,
            originalBase64 = "YWJj"
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val last = translated.flow.nodes.last()
        val nativeEditedFlow = translated.flow.copy(
            nodes = translated.flow.nodes + end,
            connections = translated.flow.connections + AutomationConnection(last.id, toNodeId = end.id)
        )
        val result = runtime { _, _ -> throw AssertionError("Translated local-only blocks need no external dispatcher") }
            .execute(nativeEditedFlow, "MANUAL")
        assertTrue(result.completed)
        assertEquals("true", result.variables["importedFlag"])
        assertTrue(result.trace.any { it.startsWith("WAIT:") })
        assertTrue(translated.flow.sourceExtensions.containsKey("originalFloBase64"))
    }

    private fun runtime(dispatch: suspend (AutomationNode, Map<String, String>) -> RuntimeActionResult) =
        AutomationFlowRuntime(AutomationRuntimeActionDispatcher(dispatch))

    private fun flow(vararg nodes: AutomationNode) = AutomationFlow(
        name = "Runtime test",
        nodes = nodes.toList(),
        connections = nodes.toList().zipWithNext().map { (from, to) -> AutomationConnection(from.id, toNodeId = to.id) }
    )
}
