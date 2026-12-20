package com.maino.evolve.ui.graph

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import io.github.kotlinflow.models.EmptyEdgeData
import io.github.kotlinflow.models.Node
import io.github.kotlinflow.models.XYPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KotlinFlowGraphAdapterTest {
    @Test fun fiberBlocksExposeNewAndOkOutputPorts() {
        val subroutine = AutomationNode(type = AutomationBlockType.SUBROUTINE)
        val fork = AutomationNode(type = AutomationBlockType.FORK)

        assertEquals(listOf("NEW", "OK"), KotlinFlowGraphAdapter.inspectorOutputPortIds(subroutine))
        assertEquals(listOf("NEW", "OK"), KotlinFlowGraphAdapter.inspectorOutputPortIds(fork))
    }

    @Test
    fun mapsCanonicalNodesAndConnectionsIntoEditorModels() {
        val flow = sampleFlow()
        val graph = KotlinFlowGraphAdapter.toEditorGraph(flow)

        assertEquals(listOf("trigger", "action"), graph.nodes.map { it.id })
        assertEquals(XYPosition(42f, 64f), graph.nodes.first().position)
        assertEquals("WIFI_CONNECTED", graph.nodes.first().type)
        assertEquals("TRUE", graph.edges.single().sourceHandle)
        assertEquals("trigger", graph.edges.single().source)
        assertEquals("action", graph.edges.single().target)
    }

    @Test
    fun appliesEditorChangesWithoutDroppingFlowMetadataOrNodeConfiguration() {
        val flow = sampleFlow()
        val graph = KotlinFlowGraphAdapter.toEditorGraph(flow)
        val moved = graph.nodes.map { node ->
            if (node.id == "action") node.copy(position = XYPosition(180f, 240f)) else node
        }
        val updated = KotlinFlowGraphAdapter.applyEditorGraph(flow, moved, graph.edges)

        assertEquals(flow.name, updated.name)
        assertEquals(flow.variables, updated.variables)
        assertEquals(flow.constraints, updated.constraints)
        assertEquals(flow.sourceFormat, updated.sourceFormat)
        assertEquals(flow.sourceVersion, updated.sourceVersion)
        assertEquals(flow.sourcePayloadBase64, updated.sourcePayloadBase64)
        assertEquals("Open app", updated.nodes.last().title)
        assertEquals("com.example.app", updated.nodes.last().config["packageName"])
        assertEquals("180.0", updated.nodes.last().config["canvasX"])
        assertEquals("240.0", updated.nodes.last().config["canvasY"])
        assertEquals(flow.connections, updated.connections)
    }


    @Test
    fun preservesImportedSourceBranchMetadataWhenCanvasGraphIsApplied() {
        val flow = sampleFlow().copy(
            connections = listOf(AutomationConnection("trigger", "TRUE", "action", "onComplete"))
        )
        val graph = KotlinFlowGraphAdapter.toEditorGraph(flow)
        val updated = KotlinFlowGraphAdapter.applyEditorGraph(flow, graph.nodes, graph.edges)

        assertEquals("onComplete", updated.connections.single().sourceBranch)
        assertEquals(flow.sourcePayloadBase64, updated.sourcePayloadBase64)
    }


    @Test
    fun newCanvasEdgesDoNotInheritAnUnrelatedImportedConnectorLabel() {
        val flow = sampleFlow().copy(
            connections = listOf(AutomationConnection("trigger", "TRUE", "action", "onComplete"))
        )
        val graph = KotlinFlowGraphAdapter.toEditorGraph(flow)
        val replacementEdge = graph.edges.single().copy(target = "missing-target")
        val updated = KotlinFlowGraphAdapter.applyEditorGraph(flow, graph.nodes, listOf(replacementEdge))

        assertNull(updated.connections.single().sourceBranch)
    }

    @Test
    fun sourcePortsMirrorImportedAndNativeBranchConnections() {
        val flow = sampleFlow()
        assertEquals(listOf("TRUE"), KotlinFlowGraphAdapter.sourcePortIds(flow, "trigger"))

        val branch = AutomationNode(id = "branch", type = AutomationBlockType.CONDITION)
        val branchFlow = flow.copy(
            nodes = listOf(branch),
            connections = listOf(AutomationConnection("branch", "YES", "yes"), AutomationConnection("branch", "NO", "no"))
        )
        assertEquals(listOf("YES", "NO"), KotlinFlowGraphAdapter.sourcePortIds(branchFlow, "branch"))

        val unconnected = flow.copy(nodes = listOf(AutomationNode(id = "new", type = AutomationBlockType.OPEN_APP)), connections = emptyList())
        assertEquals(listOf("NEXT"), KotlinFlowGraphAdapter.sourcePortIds(unconnected, "new"))
    }

    @Test
    fun ForEachExposesDoAndOkOutputHandlesEvenBeforeConnectionsExist() {
        val each = AutomationNode(id = "each", type = AutomationBlockType.FOR_EACH)
        val flow = sampleFlow().copy(nodes = listOf(each), connections = emptyList())
        assertEquals(listOf("DO", "OK"), KotlinFlowGraphAdapter.sourcePortIds(flow, "each"))
    }

    @Test
    fun typedDecisionAndForEachNodesExposeTheirRequiredOutputHandles() {
        val battery = AutomationNode(id = "battery", type = AutomationBlockType.CHECK_BATTERY)
        val each = AutomationNode(id = "each", type = AutomationBlockType.FOR_EACH)
        val flow = sampleFlow().copy(nodes = listOf(battery, each), connections = emptyList())
        assertEquals(listOf("YES", "NO"), KotlinFlowGraphAdapter.sourcePortIds(flow, "battery"))
        assertEquals(listOf("DO", "OK"), KotlinFlowGraphAdapter.sourcePortIds(flow, "each"))
    }

    @Test
    fun blockSearchMatchesTitlesTypesAndConfigurationCaseInsensitively() {
        val node = AutomationNode(
            id = "wifi",
            type = AutomationBlockType.WIFI_CONNECTED,
            title = "Hotel Wi-Fi connected",
            config = mapOf("ssid" to "THE CAPITAL - CONNECT")
        )
        assertTrue(KotlinFlowGraphAdapter.matchesNodeSearch(node, "hotel"))
        assertTrue(KotlinFlowGraphAdapter.matchesNodeSearch(node, "wifi_connected"))
        assertTrue(KotlinFlowGraphAdapter.matchesNodeSearch(node, "the capital"))
        assertTrue(KotlinFlowGraphAdapter.matchesNodeSearch(node, "SSID"))
        assertTrue(KotlinFlowGraphAdapter.matchesNodeSearch(node, "  "))
        assertTrue(!KotlinFlowGraphAdapter.matchesNodeSearch(node, "bluetooth"))
    }

    @Test
    fun inspectorPortsMatchEachControlBlockContract() {
        assertEquals(
            listOf("DO", "OK"),
            KotlinFlowGraphAdapter.inspectorOutputPortIds(
                AutomationNode(id = "each", type = AutomationBlockType.FOR_EACH)
            )
        )
        assertEquals(
            listOf("NEXT", "ERROR"),
            KotlinFlowGraphAdapter.inspectorOutputPortIds(
                AutomationNode(id = "loop", type = AutomationBlockType.LOOP)
            )
        )
        assertEquals(
            listOf("YES", "NO"),
            KotlinFlowGraphAdapter.inspectorOutputPortIds(
                AutomationNode(id = "branch", type = AutomationBlockType.CONDITION)
            )
        )
        assertTrue(
            KotlinFlowGraphAdapter.inspectorOutputPortIds(
                AutomationNode(id = "end", type = AutomationBlockType.END)
            ).isEmpty()
        )
    }

    @Test
    fun supportsEmptyGraphsAndPreservesUnknownNodePayload() {
        val empty = sampleFlow().copy(nodes = emptyList(), connections = emptyList())
        assertTrue(KotlinFlowGraphAdapter.toEditorGraph(empty).nodes.isEmpty())

        val opaque = AutomationNode(
            id = "opaque",
            type = AutomationBlockType.OPAQUE_IMPORTED,
            title = "Unknown imported block",
            config = mapOf("raw" to "preserve-me")
        )
        val flow = sampleFlow().copy(nodes = listOf(opaque), connections = emptyList())
        val graph = KotlinFlowGraphAdapter.toEditorGraph(flow)
        val restored = KotlinFlowGraphAdapter.applyEditorGraph(flow, graph.nodes, graph.edges)
        assertEquals("preserve-me", restored.nodes.single().config["raw"])
    }

    private fun sampleFlow() = AutomationFlow(
        id = "adapter-fixture",
        name = "Adapter fixture",
        nodes = listOf(
            AutomationNode(
                id = "trigger",
                type = AutomationBlockType.WIFI_CONNECTED,
                config = mapOf("canvasX" to "42", "canvasY" to "64", "ssid" to "MainoWiFi")
            ),
            AutomationNode(
                id = "action",
                type = AutomationBlockType.OPEN_APP,
                title = "Open app",
                config = mapOf("packageName" to "com.example.app")
            )
        ),
        connections = listOf(AutomationConnection("trigger", "TRUE", "action")),
        variables = mapOf("counter" to "0"),
        constraints = listOf("maxSteps=20"),
        sourceFormat = "LLAMALAB_FLO_PARTIAL",
        sourceVersion = "114",
        sourcePayloadBase64 = "AAECAw=="
    )
}
