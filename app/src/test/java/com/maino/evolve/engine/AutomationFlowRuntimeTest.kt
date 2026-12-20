package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowSimulator
import com.maino.evolve.automation.AutomationNode
import com.maino.evolve.automation.VirtualDeviceState
import org.junit.Assert.*
import org.junit.Test

class AutomationFlowRuntimeTest {
    @Test fun dispatchesActionNodesAndCompletesGraph() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.ACTION, config = mapOf("action" to "CUSTOM"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val dispatched = mutableListOf<String>()
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { node ->
            dispatched += node.config["action"].orEmpty()
            WorkflowActionOutcome(true, "handled")
        })
        val result = runtime.execute(
            AutomationFlow("runtime", "Runtime", listOf(trigger, action, end), listOf(
                AutomationConnection(trigger.id, toNodeId = action.id),
                AutomationConnection(action.id, toNodeId = end.id)
            )), "MANUAL"
        )
        assertTrue(result.completed)
        assertEquals(listOf("CUSTOM"), dispatched)
        assertEquals("FLOW END", result.trace.last())
    }

    @Test fun executesTheBranchBelongingToTheSelectedTriggerNode() {
        val wifi = AutomationNode(id = "wifi-entry", type = AutomationBlockType.WIFI_CONNECTED)
        val battery = AutomationNode(id = "battery-entry", type = AutomationBlockType.BATTERY_CHANGED)
        val wifiAction = AutomationNode(id = "wifi-action", type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "wifi"))
        val batteryAction = AutomationNode(id = "battery-action", type = AutomationBlockType.LOG_EVENT, config = mapOf("message" to "battery"))
        val end1 = AutomationNode(id = "end1", type = AutomationBlockType.END)
        val end2 = AutomationNode(id = "end2", type = AutomationBlockType.END)
        val dispatched = mutableListOf<String>()
        val flow = AutomationFlow("multi", "Multi trigger", listOf(wifi, battery, wifiAction, batteryAction, end1, end2), listOf(
            AutomationConnection(wifi.id, toNodeId = wifiAction.id),
            AutomationConnection(wifiAction.id, toNodeId = end1.id),
            AutomationConnection(battery.id, toNodeId = batteryAction.id),
            AutomationConnection(batteryAction.id, toNodeId = end2.id)
        ))
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { node ->
            dispatched += node.config["message"].orEmpty()
            WorkflowActionOutcome(true, "ok")
        })
        assertTrue(runtime.execute(flow, battery.id).completed)
        assertEquals(listOf("battery"), dispatched)
    }

    @Test fun stopsAndReportsUnavailableCapability() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.OPEN_APP)
        val end = AutomationNode(type = AutomationBlockType.END)
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher {
            WorkflowActionOutcome(false, "Accessibility capability unavailable.")
        })
        val result = runtime.execute(
            AutomationFlow("missing-capability", "Missing capability", listOf(trigger, action, end), listOf(
                AutomationConnection(trigger.id, toNodeId = action.id),
                AutomationConnection(action.id, toNodeId = end.id)
            )), "MANUAL"
        )
        assertFalse(result.completed)
        assertEquals("Accessibility capability unavailable.", result.blockedReason)
    }

    @Test fun evaluatesTypedMacroDroidConstraintsFromRuntimeVariables() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val charging = AutomationNode(type = AutomationBlockType.CHECK_CHARGING)
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val dispatched = mutableListOf<String>()
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { node ->
            dispatched += node.type.name
            WorkflowActionOutcome(true, "logged")
        })
        val flow = AutomationFlow("constraint", "Charging constraint", listOf(trigger, charging, log, end), listOf(
            AutomationConnection(trigger.id, toNodeId = charging.id),
            AutomationConnection(charging.id, "YES", log.id),
            AutomationConnection(charging.id, "NO", end.id),
            AutomationConnection(log.id, toNodeId = end.id)
        ))
        assertTrue(runtime.execute(flow, "MANUAL", mapOf("CHARGING" to "true")).completed)
        assertEquals(listOf("LOG_EVENT"), dispatched)
        dispatched.clear()
        assertTrue(runtime.execute(flow, "MANUAL", mapOf("Charging" to "false")).completed)
        assertTrue(dispatched.isEmpty())
    }

    @Test fun evaluatesBatteryAndOvernightTimeRangeConditions() {
        fun evaluate(type: AutomationBlockType, config: Map<String, String>, variables: Map<String, String>): WorkflowRuntimeResult {
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val condition = AutomationNode(type = type, config = config)
            val yes = AutomationNode(type = AutomationBlockType.END)
            val no = AutomationNode(type = AutomationBlockType.END)
            val flow = AutomationFlow("typed-condition", "Typed condition", listOf(trigger, condition, yes, no), listOf(
                AutomationConnection(trigger.id, toNodeId = condition.id),
                AutomationConnection(condition.id, "YES", yes.id),
                AutomationConnection(condition.id, "NO", no.id)
            ))
            return AutomationFlowRuntime(WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") })
                .execute(flow, "MANUAL", variables)
        }
        val battery = evaluate(
            AutomationBlockType.CHECK_BATTERY,
            mapOf("thresholdPercent" to "20"),
            mapOf("BATTERYPERCENT" to "15")
        )
        assertTrue(battery.trace.contains("CONDITION CHECK_BATTERY=true"))
        val invalidBatteryThreshold = evaluate(
            AutomationBlockType.CHECK_BATTERY,
            mapOf("thresholdPercent" to "150"),
            mapOf("batteryPercent" to "99")
        )
        assertTrue(invalidBatteryThreshold.trace.contains("CONDITION CHECK_BATTERY=false"))
        val missingSsid = evaluate(
            AutomationBlockType.CHECK_WIFI_SSID,
            emptyMap(),
            mapOf("WIFISSID" to "Home")
        )
        assertTrue(missingSsid.trace.contains("CONDITION CHECK_WIFI_SSID=false"))
        val matchingSsid = evaluate(
            AutomationBlockType.CHECK_WIFI_SSID,
            mapOf("ssid" to "Home"),
            mapOf("wifiSsid" to "Home")
        )
        assertTrue(matchingSsid.trace.contains("CONDITION CHECK_WIFI_SSID=true"))
        val overnight = evaluate(
            AutomationBlockType.CHECK_TIME_RANGE,
            mapOf("startTime" to "22:00", "endTime" to "06:00"),
            mapOf("LOCALTIME" to "23:30")
        )
        assertTrue(overnight.trace.contains("CONDITION CHECK_TIME_RANGE=true"))
        val outside = evaluate(
            AutomationBlockType.CHECK_TIME_RANGE,
            mapOf("startTime" to "22:00", "endTime" to "06:00"),
            mapOf("LocalTime" to "12:00")
        )
        assertTrue(outside.trace.contains("CONDITION CHECK_TIME_RANGE=false"))
    }

    @Test fun routesConditionToCorrectBranch() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "ready"))
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val runtime = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "logged") },
            WorkflowConditionEvaluator { _, vars -> vars["ready"] == "true" }
        )
        val flow = AutomationFlow("branch", "Branch", listOf(trigger, branch, yes, no), listOf(
            AutomationConnection(trigger.id, toNodeId = branch.id),
            AutomationConnection(branch.id, "YES", yes.id),
            AutomationConnection(branch.id, "NO", no.id),
            AutomationConnection(no.id, toNodeId = yes.id)
        ))
        assertTrue(runtime.execute(flow, "MANUAL", mapOf("ready" to "true")).completed)
        assertTrue(runtime.execute(flow, "MANUAL", mapOf("ready" to "false")).completed)
    }

    @Test fun rejectsMismatchedTriggerBeforeDispatch() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { throw AssertionError("Must not dispatch") })
        val flow = AutomationFlow("trigger", "Trigger", listOf(trigger, end),
            listOf(AutomationConnection(trigger.id, toNodeId = end.id)))
        assertFalse(runtime.execute(flow, "WIFI_DISCONNECTED").completed)
    }

    @Test fun interruptedExecutionStopsBeforeTheNextDeviceAction() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val action = AutomationNode(type = AutomationBlockType.OPEN_APP)
        val end = AutomationNode(type = AutomationBlockType.END)
        var dispatchCount = 0
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher {
            dispatchCount++
            WorkflowActionOutcome(true, "must not run")
        })
        val flow = AutomationFlow("cancel", "Cancellation", listOf(trigger, action, end), listOf(
            AutomationConnection(trigger.id, toNodeId = action.id),
            AutomationConnection(action.id, toNodeId = end.id)
        ))
        Thread.currentThread().interrupt()
        val result = try {
            runtime.execute(flow, "MANUAL")
        } finally {
            Thread.interrupted()
        }
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("cancelled"))
        assertEquals(0, dispatchCount)
    }

    @Test fun opaqueImportedBlocksFailExplicitly() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val opaque = AutomationNode(type = AutomationBlockType.OPAQUE_IMPORTED, title = "Unknown imported action")
        val end = AutomationNode(type = AutomationBlockType.END)
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { throw AssertionError("Opaque block must not dispatch") })
        val flow = AutomationFlow("opaque", "Opaque", listOf(trigger, opaque, end), listOf(
            AutomationConnection(trigger.id, toNodeId = opaque.id),
            AutomationConnection(opaque.id, toNodeId = end.id)
        ))
        val result = runtime.execute(flow, "MANUAL")
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("unsupported"))
    }

    @Test fun declaredFlowVariablesProvideDefaultsAndSessionValuesOverrideCaseInsensitively() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val branch = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf("expression" to "isReady"))
        val yes = AutomationNode(type = AutomationBlockType.END, title = "Ready")
        val no = AutomationNode(type = AutomationBlockType.END, title = "Not ready")
        val flow = AutomationFlow(
            "flow-variable-defaults", "Flow variable defaults",
            listOf(trigger, branch, yes, no),
            listOf(
                AutomationConnection(trigger.id, toNodeId = branch.id),
                AutomationConnection(branch.id, "YES", yes.id),
                AutomationConnection(branch.id, "NO", no.id)
            ),
            variables = mapOf("isReady" to "1")
        )
        val runtime = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        )
        val defaultResult = runtime.execute(flow, "MANUAL")
        assertTrue(defaultResult.completed)
        assertTrue(defaultResult.trace.contains("CONDITION BRANCH=true"))

        val overrideResult = runtime.execute(flow, "MANUAL", mapOf("ISREADY" to "0"))
        assertTrue(overrideResult.completed)
        assertTrue(overrideResult.trace.contains("CONDITION BRANCH=false"))
        assertEquals(setOf("isReady"), overrideResult.variables.keys)
        assertEquals("0", overrideResult.variables["isReady"])
    }

    @Test fun setVariableUpdatesExistingNameWithoutChangingItsCase() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val assignment = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "result", "value" to "42")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("variable-case", "Variable case", listOf(trigger, assignment, end), listOf(
            AutomationConnection(trigger.id, toNodeId = assignment.id),
            AutomationConnection(assignment.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL", mapOf("Result" to "0"))
        assertTrue(result.completed)
        assertEquals(setOf("Result"), result.variables.keys)
        assertEquals("42", result.variables["Result"])
    }

    @Test fun dictionaryBlocksCreateMissingValuesAndConvertNullKeysToText() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val put = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "settings", "key" to "null", "value" to "null",
            "oldValueVariable" to "previous"
        ))
        val remove = AutomationNode(type = AutomationBlockType.DICTIONARY_REMOVE, config = mapOf(
            "dictionaryName" to "settings", "key" to "null", "oldValueVariable" to "removed"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("dictionary-null", "Dictionary null", listOf(trigger, put, remove, end), listOf(
            AutomationConnection(trigger.id, toNodeId = put.id),
            AutomationConnection(put.id, toNodeId = remove.id),
            AutomationConnection(remove.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL")
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("{}", result.variables["settings"])
        assertEquals("null", result.variables["previous"])
        assertEquals("null", result.variables["removed"])
    }

    @Test fun dictionaryPutRetainsAutomateConversionType() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val put = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "extras", "key" to "\"link\"",
            "value" to "\"https://example.com\"", "valueType" to "Uri"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("dictionary-type", "Dictionary type", listOf(trigger, put, end), listOf(
            AutomationConnection(trigger.id, toNodeId = put.id),
            AutomationConnection(put.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL")
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("{\"link\" as Uri:\"https://example.com\"}", result.variables["extras"])
    }

    @Test fun forEachIteratesArraysDictionariesTextAndNumericCounts() {
        fun run(container: String): List<Map<String, String>> {
            val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
            val each = AutomationNode(type = AutomationBlockType.FOR_EACH, config = mapOf(
                "container" to container,
                "valueVariable" to "entry",
                "indexVariable" to "entryIndex",
                "keyVariable" to "entryKey"
            ))
            val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
            val end = AutomationNode(type = AutomationBlockType.END)
            val flow = AutomationFlow("for-each", "For Each", listOf(trigger, each, log, end), listOf(
                AutomationConnection(trigger.id, toNodeId = each.id),
                AutomationConnection(each.id, "DO", log.id),
                AutomationConnection(each.id, "OK", end.id),
                AutomationConnection(log.id, toNodeId = each.id)
            ))
            val seen = mutableListOf<Map<String, String>>()
            val dispatcher = object : ContextualWorkflowActionDispatcher {
                override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                    seen += variables.toMap()
                    return WorkflowActionOutcome(true, "captured")
                }
            }
            val result = AutomationFlowRuntime(dispatcher).execute(flow, "MANUAL")
            assertTrue(result.blockedReason.orEmpty(), result.completed)
            return seen
        }

        val array = run("[10,20]")
        assertEquals(listOf("10.0", "20.0"), array.map { it["entry"] })
        assertEquals(listOf("0.0", "1.0"), array.map { it["entryIndex"] })

        val dictionary = run("{\"first\":1,\"second\":2}")
        assertEquals(listOf("1.0", "2.0"), dictionary.map { it["entry"] })
        assertEquals(listOf("\"first\"", "\"second\""), dictionary.map { it["entryKey"] })

        val text = run("\"A😀\"")
        assertEquals(listOf("\"A\"", "\"😀\""), text.map { it["entry"] })

        val count = run("3")
        assertEquals(listOf("0.0", "1.0", "2.0"), count.map { it["entry"] })
        assertEquals(listOf("0.0", "1.0", "2.0"), count.map { it["entryIndex"] })
    }

    @Test fun forEachUsesShallowSnapshotAndEvaluatesUntilAfterEachDoPath() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(type = AutomationBlockType.FOR_EACH, config = mapOf(
            "container" to "items", "valueVariable" to "entry", "indexVariable" to "idx", "until" to "idx = 1"
        ))
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val set = AutomationNode(type = AutomationBlockType.ARRAY_SET, config = mapOf(
            "arrayName" to "items", "index" to "idx", "value" to "99"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("for-each-snapshot", "For Each snapshot", listOf(trigger, each, log, set, end), listOf(
            AutomationConnection(trigger.id, toNodeId = each.id),
            AutomationConnection(each.id, "DO", log.id),
            AutomationConnection(each.id, "OK", end.id),
            AutomationConnection(log.id, toNodeId = set.id),
            AutomationConnection(set.id, toNodeId = each.id)
        ))
        val seen = mutableListOf<String?>()
        val dispatcher = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                seen += variables["entry"]
                return WorkflowActionOutcome(true, "captured")
            }
        }
        val result = AutomationFlowRuntime(dispatcher).execute(flow, "MANUAL", mapOf("items" to "[10,20,30]"))
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals(listOf("10.0", "20.0"), seen)
        assertEquals("[99.0,99.0,30.0]", result.variables["items"])
    }

    @Test fun forEachMayTerminateOnItsUnconnectedOkOutput() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(type = AutomationBlockType.FOR_EACH, config = mapOf(
            "container" to "[1]", "indexVariable" to "idx"
        ))
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val flow = AutomationFlow("for-each-no-ok", "For Each without OK target", listOf(trigger, each, log), listOf(
            AutomationConnection(trigger.id, toNodeId = each.id),
            AutomationConnection(each.id, "DO", log.id),
            AutomationConnection(log.id, toNodeId = each.id)
        ))
        val runtime = AutomationFlowRuntime(WorkflowActionDispatcher { WorkflowActionOutcome(true, "logged") })
        val result = runtime.execute(flow, "MANUAL")
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("0.0", result.variables["idx"])

        val simulated = AutomationFlowSimulator().run(flow, "MANUAL")
        assertTrue(simulated.blockedReason.orEmpty(), simulated.completed)
        assertEquals(1, simulated.finalState.simulatedLogEntries)
    }

    @Test fun virtualSimulatorExecutesForEachAgainstAnInMemoryArray() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(type = AutomationBlockType.FOR_EACH, config = mapOf(
            "container" to "items", "valueVariable" to "entry", "indexVariable" to "idx"
        ))
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("simulated-for-each", "Simulated For Each", listOf(trigger, each, log, end), listOf(
            AutomationConnection(trigger.id, toNodeId = each.id),
            AutomationConnection(each.id, "DO", log.id),
            AutomationConnection(each.id, "OK", end.id),
            AutomationConnection(log.id, toNodeId = each.id)
        ))
        val result = AutomationFlowSimulator().run(
            flow, "MANUAL", VirtualDeviceState(arrays = mapOf("items" to listOf("alpha", "beta")))
        )
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals(2, result.finalState.simulatedLogEntries)
        assertEquals("1.0", result.finalState.variables["idx"])
        assertTrue(result.trace.any { it == "SIMULATED FOR EACH COMPLETE" })
    }

    @Test fun invalidConditionExpressionBlocksInsteadOfSilentlyTakingNoBranch() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val condition = AutomationNode(type = AutomationBlockType.BRANCH, config = mapOf(
            "expression" to "unknownConditionVariable"
        ))
        val yes = AutomationNode(type = AutomationBlockType.END)
        val no = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("invalid-condition", "Invalid condition", listOf(trigger, condition, yes, no), listOf(
            AutomationConnection(trigger.id, toNodeId = condition.id),
            AutomationConnection(condition.id, "YES", yes.id),
            AutomationConnection(condition.id, "NO", no.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL")
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("Unknown variable"))
    }

    @Test fun malformedExistingArrayAndDictionaryValuesBlockWithoutOverwritingThem() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val arrayAdd = AutomationNode(type = AutomationBlockType.ARRAY_ADD, config = mapOf(
            "arrayName" to "items", "value" to "1"
        ))
        val arrayEnd = AutomationNode(type = AutomationBlockType.END)
        val arrayFlow = AutomationFlow("bad-array", "Malformed array", listOf(trigger, arrayAdd, arrayEnd), listOf(
            AutomationConnection(trigger.id, toNodeId = arrayAdd.id),
            AutomationConnection(arrayAdd.id, toNodeId = arrayEnd.id)
        ))
        val arrayResult = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(arrayFlow, "MANUAL", mapOf("items" to "missingArrayValue"))
        assertFalse(arrayResult.completed)
        assertTrue(arrayResult.blockedReason.orEmpty().contains("Unknown variable"))
        assertEquals("missingArrayValue", arrayResult.variables["items"])

        val dictionaryPut = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "settings", "key" to "\"mode\"", "value" to "\"safe\""
        ))
        val dictionaryEnd = AutomationNode(type = AutomationBlockType.END)
        val dictionaryFlow = AutomationFlow("bad-dictionary", "Malformed dictionary", listOf(trigger, dictionaryPut, dictionaryEnd), listOf(
            AutomationConnection(trigger.id, toNodeId = dictionaryPut.id),
            AutomationConnection(dictionaryPut.id, toNodeId = dictionaryEnd.id)
        ))
        val dictionaryResult = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(dictionaryFlow, "MANUAL", mapOf("settings" to "missingDictionaryValue"))
        assertFalse(dictionaryResult.completed)
        assertTrue(dictionaryResult.blockedReason.orEmpty().contains("Unknown variable"))
        assertEquals("missingDictionaryValue", dictionaryResult.variables["settings"])
    }

    @Test fun invalidSetVariableExpressionBlocksInsteadOfBecomingLiteralText() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val assignment = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "result", "value" to "missingVariable")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("invalid-expression", "Invalid expression", listOf(trigger, assignment, end), listOf(
            AutomationConnection(trigger.id, toNodeId = assignment.id),
            AutomationConnection(assignment.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL")
        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("Unknown variable"))
        assertFalse(result.variables.containsKey("result"))

        val divideByZero = assignment.copy(config = mapOf("name" to "result", "value" to "1n / 0n"))
        val arithmeticFlow = flow.copy(id = "arithmetic-error", nodes = listOf(trigger, divideByZero, end))
        val arithmeticResult = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(arithmeticFlow, "MANUAL")
        assertFalse(arithmeticResult.completed)
        assertTrue(arithmeticResult.blockedReason.orEmpty().contains("expression"))
    }

    @Test fun executesArrayAddAndSetWithExpressionValues() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val add = AutomationNode(type = AutomationBlockType.ARRAY_ADD, config = mapOf(
            "arrayName" to "items", "index" to "1", "value" to "\"new\""
        ))
        val set = AutomationNode(type = AutomationBlockType.ARRAY_SET, config = mapOf(
            "arrayName" to "items", "index" to "0", "value" to "42"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("array", "Array", listOf(trigger, add, set, end), listOf(
            AutomationConnection(trigger.id, toNodeId = add.id),
            AutomationConnection(add.id, toNodeId = set.id),
            AutomationConnection(set.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(WorkflowActionDispatcher { WorkflowActionOutcome(true, "ok") })
            .execute(flow, "MANUAL", mapOf("items" to "[1,2]"))
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("[42.0,\"new\",2.0]", result.variables["items"])
    }

    @Test fun arrayBlocksUseAutomateDefaultIndicesAndPadWithNull() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val add = AutomationNode(type = AutomationBlockType.ARRAY_ADD, config = mapOf(
            "arrayName" to "items", "index" to "3", "value" to "7"
        ))
        val set = AutomationNode(type = AutomationBlockType.ARRAY_SET, config = mapOf(
            "arrayName" to "items", "index" to "null", "value" to "9"
        ))
        val remove = AutomationNode(type = AutomationBlockType.ARRAY_REMOVE, config = mapOf(
            "arrayName" to "items", "oldValueVariable" to "removed"
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("array-defaults", "Array defaults", listOf(trigger, add, set, remove, end), listOf(
            AutomationConnection(trigger.id, toNodeId = add.id),
            AutomationConnection(add.id, toNodeId = set.id),
            AutomationConnection(set.id, toNodeId = remove.id),
            AutomationConnection(remove.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(
            WorkflowActionDispatcher { WorkflowActionOutcome(true, "unused") }
        ).execute(flow, "MANUAL", mapOf("items" to "[1]"))
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("[null,null,7.0,9.0]", result.variables["items"])
        assertEquals("1.0", result.variables["removed"])
    }

    @Test fun executesDictionaryPutAndRemoveAndCapturesOldValue() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val put = AutomationNode(type = AutomationBlockType.DICTIONARY_PUT, config = mapOf(
            "dictionaryName" to "settings", "key" to "\"mode\"", "value" to "\"fast\"",
            "oldValueVariable" to "previous"
        ))
        val remove = AutomationNode(type = AutomationBlockType.DICTIONARY_REMOVE, config = mapOf(
            "dictionaryName" to "settings", "key" to "\"mode\""
        ))
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow("dictionary", "Dictionary", listOf(trigger, put, remove, end), listOf(
            AutomationConnection(trigger.id, toNodeId = put.id),
            AutomationConnection(put.id, toNodeId = remove.id),
            AutomationConnection(remove.id, toNodeId = end.id)
        ))
        val result = AutomationFlowRuntime(WorkflowActionDispatcher { WorkflowActionOutcome(true, "ok") })
            .execute(flow, "MANUAL", mapOf("settings" to "{\"mode\":\"slow\"}"))
        assertTrue(result.blockedReason.orEmpty(), result.completed)
        assertEquals("\"slow\"", result.variables["previous"])
        assertEquals("{}", result.variables["settings"])
    }

    @Test fun forEachPreservesSupplementaryUnicodeCodePointsAndEntryIndices() {
        val trigger = AutomationNode(type = AutomationBlockType.TRIGGER)
        val each = AutomationNode(
            type = AutomationBlockType.FOR_EACH,
            config = mapOf(
                "container" to "\"A😀B\"",
                "valueVariable" to "entry",
                "indexVariable" to "entryIndex"
            )
        )
        val capture = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val observed = mutableListOf<Pair<String?, String?>>()
        val dispatcher = object : ContextualWorkflowActionDispatcher {
            override fun dispatch(node: AutomationNode, variables: Map<String, String>): WorkflowActionOutcome {
                observed += variables.entries.firstOrNull { it.key.equals("entry", true) }?.value to
                    variables.entries.firstOrNull { it.key.equals("entryIndex", true) }?.value
                return WorkflowActionOutcome(true, "captured")
            }
        }
        val flow = AutomationFlow(
            "for-each-unicode", "For Each Unicode",
            listOf(trigger, each, capture, end),
            listOf(
                AutomationConnection(trigger.id, toNodeId = each.id),
                AutomationConnection(each.id, "DO", capture.id),
                AutomationConnection(capture.id, toNodeId = each.id),
                AutomationConnection(each.id, "OK", end.id)
            )
        )

        val result = AutomationFlowRuntime(dispatcher).execute(flow, "MANUAL")

        assertTrue(result.completed)
        assertEquals(listOf("\"A\"" to "0.0", "\"😀\"" to "1.0", "\"B\"" to "2.0"), observed)
    }

}
