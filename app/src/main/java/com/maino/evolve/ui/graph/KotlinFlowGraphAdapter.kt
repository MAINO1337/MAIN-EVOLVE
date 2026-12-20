package com.maino.evolve.ui.graph

import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import io.github.kotlinflow.models.Edge
import io.github.kotlinflow.models.EmptyEdgeData
import io.github.kotlinflow.models.Node
import io.github.kotlinflow.models.XYPosition

/**
 * Boundary adapter between MAINO's persisted graph schema and KotlinFlow's
 * visual graph model. The MAINO AutomationFlow remains the sole source of
 * truth; library-specific models must never be persisted.
 */
object KotlinFlowGraphAdapter {
    data class EditorGraph(
        val nodes: List<Node<AutomationNode>>,
        val edges: List<Edge<EmptyEdgeData>>
    )

    fun toEditorGraph(flow: AutomationFlow): EditorGraph {
        val nodes = flow.nodes.mapIndexed { index, node ->
            Node(
                id = node.id,
                position = XYPosition(
                    x = node.config["canvasX"]?.toFloatOrNull()?.takeIf(Float::isFinite) ?: DEFAULT_X,
                    y = node.config["canvasY"]?.toFloatOrNull()?.takeIf(Float::isFinite)
                        ?: DEFAULT_Y + index * DEFAULT_VERTICAL_SPACING
                ),
                data = node,
                type = node.type.name,
                width = DEFAULT_NODE_WIDTH,
                height = DEFAULT_NODE_HEIGHT
            )
        }
        val edges = flow.connections.mapIndexed { index, connection ->
            Edge<EmptyEdgeData>(
                id = edgeId(connection, index),
                source = connection.fromNodeId,
                target = connection.toNodeId,
                sourceHandle = connection.fromPort,
                targetHandle = DEFAULT_TARGET_HANDLE,
                data = EmptyEdgeData()
            )
        }
        return EditorGraph(nodes, edges)
    }

    /** Case-insensitive search across a block's visible identity and editable configuration. */
    fun matchesNodeSearch(node: AutomationNode, query: String): Boolean {
        val term = query.trim()
        if (term.isEmpty()) return true
        return sequenceOf(node.title, node.type.name, node.type.displayName, node.type.family)
            .plus(node.config.asSequence().flatMap { sequenceOf(it.key, it.value) })
            .any { it.contains(term, ignoreCase = true) }
    }

    /** Output ports shown in the Studio inspector, matching runtime/validator semantics. */
    fun inspectorOutputPortIds(node: AutomationNode): List<String> = when (node.type.name) {
        "END" -> emptyList()
        "CONDITION", "BRANCH", "CHECK_NETWORK", "CHECK_BATTERY", "CHECK_CHARGING",
        "CHECK_WIFI_SSID", "CHECK_TIME_RANGE" -> listOf("YES", "NO")
        "FOR_EACH" -> listOf("DO", "OK")
        "SUBROUTINE", "FORK" -> listOf("NEW", "OK")
        "LOOP" -> listOf("NEXT", "ERROR")
        else -> listOf("NEXT")
    }

    /** Returns exactly the output handles needed to represent this node's MAINO ports. */
    fun sourcePortIds(flow: AutomationFlow, nodeId: String): List<String> {
        val node = flow.nodes.firstOrNull { it.id == nodeId } ?: return emptyList()
        val connected = flow.connections.filter { it.fromNodeId == nodeId }.map { it.fromPort }.distinct()
        return when (node.type.name) {
            "CONDITION", "BRANCH", "CHECK_NETWORK", "CHECK_BATTERY", "CHECK_CHARGING",
            "CHECK_WIFI_SSID", "CHECK_TIME_RANGE" -> (listOf("YES", "NO") + connected).distinct()
            "FOR_EACH" -> (listOf("DO", "OK") + connected).distinct()
            "SUBROUTINE", "FORK" -> (listOf("NEW", "OK") + connected).distinct()
            "LOOP" -> (listOf("NEXT", "ERROR") + connected).distinct()
            else -> connected.ifEmpty { listOf("NEXT") }
        }
    }

    /**
     * Applies the editor's current graph back to the canonical MAINO model.
     * Flow metadata, variables, constraints, import provenance and original
     * source payload are retained from [original].
     */
    fun applyEditorGraph(
        original: AutomationFlow,
        editorNodes: List<Node<AutomationNode>>,
        editorEdges: List<Edge<EmptyEdgeData>>
    ): AutomationFlow {
        val nodes = editorNodes.map { editorNode ->
            val originalNode = editorNode.data
            originalNode.copy(
                config = originalNode.config + mapOf(
                    "canvasX" to editorNode.position.x.toString(),
                    "canvasY" to editorNode.position.y.toString()
                )
            )
        }
        val connections = editorEdges.map { edge ->
            val fromPort = edge.sourceHandle ?: DEFAULT_SOURCE_PORT
            val sourceBranch = original.connections.firstOrNull { existing ->
                existing.fromNodeId == edge.source &&
                    existing.fromPort == fromPort &&
                    existing.toNodeId == edge.target
            }?.sourceBranch
            AutomationConnection(
                fromNodeId = edge.source,
                fromPort = fromPort,
                toNodeId = edge.target,
                sourceBranch = sourceBranch
            )
        }
        return original.copy(nodes = nodes, connections = connections)
    }

    private fun edgeId(connection: AutomationConnection, index: Int): String =
        "edge-$index-${connection.fromNodeId}-${connection.fromPort}-${connection.toNodeId}"

    private const val DEFAULT_X = 24f
    private const val DEFAULT_Y = 24f
    private const val DEFAULT_VERTICAL_SPACING = 132f
    private const val DEFAULT_NODE_WIDTH = 224f
    private const val DEFAULT_NODE_HEIGHT = 92f
    private const val DEFAULT_SOURCE_PORT = "NEXT"
    private const val DEFAULT_TARGET_HANDLE = "input"
}
