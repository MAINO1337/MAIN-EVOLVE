package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class DeepAuditTest {
    private fun flow(vararg nodes: AutomationNode, edges: List<AutomationConnection>): AutomationFlow =
        AutomationFlow(name = "Deep audit", nodes = nodes.toList(), connections = edges)

    private fun trigger() = AutomationNode(
        type = AutomationBlockType.TRIGGER,
        title = "Manual trigger",
        config = mapOf("event" to "MANUAL")
    )

    @Test fun nativeCodecRoundTripPreservesGraphAndMetadata() {
        val start = trigger()
        val set = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            title = "Set mode",
            config = mapOf("name" to "mode", "value" to "active")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val original = AutomationFlow(
            id = "audit-flow",
            name = "Round trip",
            nodes = listOf(start, set, end),
            connections = listOf(
                AutomationConnection(start.id, "NEXT", set.id),
                AutomationConnection(set.id, "NEXT", end.id)
            ),
            variables = mapOf("seed" to "local"),
            constraints = listOf("offline-only"),
            sourceFormat = "AUDIT_FIXTURE",
            sourceVersion = "7"
        )

        val decoded = AutomationFlowCodec.decode(AutomationFlowCodec.encode(original))

        assertEquals(
            original,
            decoded.copy(
                nodes = decoded.nodes.map { it.copy(sourceJson = null, sourceConfigJson = null) },
                connections = decoded.connections.map { it.copy(sourceJson = null) },
                sourceVariablesJson = null,
                sourceConstraintsJson = null
            )
        )
    }

    @Test fun unknownNativeBlockIsPreservedAsOpaqueAndNotReinterpreted() {
        val raw = """{"format":"MAINO_FLOW","version":1,"name":"Unknown","nodes":[{"id":"t","type":"TRIGGER","title":"Start","config":{"event":"MANUAL"}},{"id":"x","type":"FUTURE_BLOCK_V99","title":"Future","config":{"payload":"keep"}}],"connections":[{"from":"t","port":"NEXT","to":"x"}]}"""

        val decoded = AutomationFlowCodec.decode(raw)
        val unknown = decoded.nodes.first { it.id == "x" }

        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, unknown.type)
        assertEquals("FUTURE_BLOCK_V99", unknown.config["unmappedType"])
        assertEquals("keep", unknown.config["payload"])
    }

    @Test fun legacyWorkflowMigrationRetainsUnknownSteps() {
        val migrated = AutomationFlowCodec.fromLegacySteps(
            "TRIGGER:MANUAL\nCHECK_NETWORK\nFUTURE_STEP\nEND"
        )

        assertEquals(4, migrated.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, migrated.nodes[0].type)
        assertEquals(AutomationBlockType.CHECK_NETWORK, migrated.nodes[1].type)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, migrated.nodes[2].type)
        assertEquals("FUTURE_STEP", migrated.nodes[2].config["legacyStep"])
        assertEquals(3, migrated.connections.size)
    }

    @Test fun validatorRejectsDanglingConnections() {
        val start = trigger()
        val candidate = flow(
            start,
            AutomationNode(type = AutomationBlockType.END),
            edges = listOf(AutomationConnection(start.id, "NEXT", "missing-node"))
        )

        val result = AutomationFlowValidator().validate(candidate)

        assertFalse(result.valid)
        assertTrue(result.issues.any { it.code == "DANGLING_EDGE" })
    }

    @Test fun validatorRejectsUnboundedLoop() {
        val start = trigger()
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "0"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            start, loop, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", loop.id),
                AutomationConnection(loop.id, "NEXT", end.id),
                AutomationConnection(loop.id, "ERROR", end.id)
            )
        )

        val result = AutomationFlowValidator().validate(candidate)

        assertFalse(result.valid)
        assertTrue(result.issues.any { it.code == "UNBOUNDED_LOOP" })
    }

    @Test fun simulatorExecutesOnlyVirtualVariableChanges() {
        val start = trigger()
        val set = AutomationNode(
            type = AutomationBlockType.SET_VARIABLE,
            config = mapOf("name" to "learned", "value" to "true")
        )
        val log = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            start, set, log, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", set.id),
                AutomationConnection(set.id, "NEXT", log.id),
                AutomationConnection(log.id, "NEXT", end.id)
            )
        )

        val result = AutomationFlowSimulator().run(candidate, "MANUAL")

        assertTrue(result.completed)
        assertEquals("true", result.finalState.variables["learned"])
        assertEquals(1, result.finalState.simulatedLogEntries)
    }

    @Test fun simulatorBlocksExternalSideEffects() {
        val start = trigger()
        val notification = AutomationNode(type = AutomationBlockType.SHOW_NOTIFICATION)
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            start, notification, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", notification.id),
                AutomationConnection(notification.id, "NEXT", end.id)
            )
        )

        val result = AutomationFlowSimulator().run(candidate, "MANUAL")

        assertFalse(result.completed)
        assertTrue(result.blockedReason.orEmpty().contains("External side effect"))
        assertEquals(0, result.finalState.simulatedLogEntries)
    }

    @Test fun simulatorRejectsMismatchedTriggerWithoutMutatingState() {
        val start = trigger()
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(start, end, edges = listOf(AutomationConnection(start.id, "NEXT", end.id)))
        val initial = VirtualDeviceState(variables = mapOf("sentinel" to "unchanged"))

        val result = AutomationFlowSimulator().run(candidate, "WIFI_CONNECTED", initial)

        assertFalse(result.completed)
        assertEquals("unchanged", result.finalState.variables["sentinel"])
        assertTrue(result.blockedReason.orEmpty().contains("Trigger"))
    }

    @Test fun importRejectsFilesOverFiveMegabytes() {
        val result = AutomationImportService.import("large.json", ByteArray(5 * 1024 * 1024 + 1))

        assertTrue(result is AutomationImportResult.Unsupported)
        assertTrue((result as AutomationImportResult.Unsupported).message.contains("5 MB"))
    }

    @Test fun importRejectsMalformedFloInsteadOfTreatingItAsNativeJson() {
        val result = AutomationImportService.import("broken.flo", byteArrayOf(1, 2, 3, 4))

        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun macroInterchangeRoundTripRetainsTriggerAndAction() {
        val start = AutomationNode(
            type = AutomationBlockType.WIFI_CONNECTED,
            title = "Wi-Fi connected",
            config = mapOf("sourceTrigger" to "WIFI_CONNECTED")
        )
        val action = AutomationNode(
            type = AutomationBlockType.ACTION,
            title = "Record event",
            config = mapOf("detail" to "network-ready")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val original = flow(
            start, action, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", action.id),
                AutomationConnection(action.id, "NEXT", end.id)
            )
        )

        val imported = MacroDroidStyleAdapter.importMacroJson(
            MacroDroidStyleAdapter.exportMacroJson(original)
        )

        assertEquals("WIFI_CONNECTED", imported.nodes.first().config["sourceTrigger"])
        assertEquals("Record event", imported.nodes.first { it.type == AutomationBlockType.ACTION }.title)
    }
    @Test fun validatorRejectsMultipleEntryTriggers() {
        val first = trigger()
        val second = trigger()
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            first, second, end,
            edges = listOf(
                AutomationConnection(first.id, "NEXT", end.id),
                AutomationConnection(second.id, "NEXT", end.id)
            )
        )

        val result = AutomationFlowValidator().validate(candidate)

        assertTrue(result.valid)
        assertFalse(result.issues.any { it.code == "MULTIPLE_TRIGGERS" })
    }

    @Test fun validatorRejectsUnreachableBlocks() {
        val start = trigger()
        val end = AutomationNode(type = AutomationBlockType.END)
        val orphan = AutomationNode(type = AutomationBlockType.LOG_EVENT)
        val candidate = flow(
            start, end, orphan,
            edges = listOf(AutomationConnection(start.id, "NEXT", end.id))
        )

        val result = AutomationFlowValidator().validate(candidate)

        assertFalse(result.valid)
        assertTrue(result.issues.any { it.code == "UNREACHABLE_BLOCKS" })
    }

    @Test fun validatorRequiresBothLoopExitConnections() {
        val start = trigger()
        val loop = AutomationNode(type = AutomationBlockType.LOOP, config = mapOf("maxIterations" to "3"))
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            start, loop, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", loop.id),
                AutomationConnection(loop.id, "NEXT", end.id)
            )
        )

        val result = AutomationFlowValidator().validate(candidate)

        assertFalse(result.valid)
        assertTrue(result.issues.any { it.code == "LOOP_OUTPUT_MISSING" })
    }
    @Test fun simulatorExitsLoopAtConfiguredIterationLimit() {
        val start = trigger()
        val loop = AutomationNode(
            type = AutomationBlockType.LOOP,
            title = "Bounded loop",
            config = mapOf("maxIterations" to "3")
        )
        val end = AutomationNode(type = AutomationBlockType.END)
        val candidate = flow(
            start, loop, end,
            edges = listOf(
                AutomationConnection(start.id, "NEXT", loop.id),
                AutomationConnection(loop.id, "NEXT", loop.id),
                AutomationConnection(loop.id, "ERROR", end.id)
            )
        )

        val result = AutomationFlowSimulator().run(candidate, "MANUAL")

        assertTrue(result.completed)
        assertTrue(result.trace.any { it.contains("iteration 3 / 3") })
        assertEquals("FLOW END", result.trace.last())
    }
}
