package com.maino.evolve.ui.graph

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automation.AutomationFlow
import io.github.kotlinflow.components.Background
import io.github.kotlinflow.components.Controls
import io.github.kotlinflow.components.Handle
import io.github.kotlinflow.components.KotlinFlow
import io.github.kotlinflow.components.MiniMap
import io.github.kotlinflow.types.BackgroundVariant
import io.github.kotlinflow.types.ColorMode
import io.github.kotlinflow.types.HandleType
import io.github.kotlinflow.types.Position
import io.github.kotlinflow.utils.addEdge
import io.github.kotlinflow.utils.applyEdgeChanges
import io.github.kotlinflow.utils.applyNodeChanges

/**
 * Phone-first interactive graph surface backed by KotlinFlow.
 * MAINO's AutomationFlow remains canonical; editor models are transient UI state.
 */
@Composable
fun KotlinFlowAutomationCanvas(
    flow: AutomationFlow,
    onFlowChanged: (AutomationFlow) -> Unit,
    modifier: Modifier = Modifier
) {
    var editorNodes by remember(flow.id) {
        mutableStateOf(KotlinFlowGraphAdapter.toEditorGraph(flow).nodes)
    }
    var editorEdges by remember(flow.id) {
        mutableStateOf(KotlinFlowGraphAdapter.toEditorGraph(flow).edges)
    }

    // Inspector and palette edits are reflected from the canonical graph.
    LaunchedEffect(flow.nodes) {
        editorNodes = KotlinFlowGraphAdapter.toEditorGraph(flow).nodes
    }
    LaunchedEffect(flow.connections) {
        editorEdges = KotlinFlowGraphAdapter.toEditorGraph(flow).edges
    }

    KotlinFlow(
        nodes = editorNodes,
        edges = editorEdges,
        modifier = modifier,
        onNodesChange = { changes ->
            val updated = applyNodeChanges(changes, editorNodes)
            editorNodes = updated
            onFlowChanged(KotlinFlowGraphAdapter.applyEditorGraph(flow, updated, editorEdges))
        },
        onEdgesChange = { changes ->
            val updated = applyEdgeChanges(changes, editorEdges)
            editorEdges = updated
            onFlowChanged(KotlinFlowGraphAdapter.applyEditorGraph(flow, editorNodes, updated))
        },
        onConnect = { connection ->
            val updated = addEdge(connection, editorEdges)
            editorEdges = updated
            onFlowChanged(KotlinFlowGraphAdapter.applyEditorGraph(flow, editorNodes, updated))
        },
        backgroundVariant = BackgroundVariant.DOTS,
        snapToGrid = true,
        snapGrid = 20f to 20f,
        fitView = true,
        colorMode = ColorMode.DARK,
        nodesDraggable = true,
        nodesConnectable = true,
        elementsSelectable = true,
        overlay = {
            Background(variant = BackgroundVariant.DOTS)
            Controls()
            MiniMap()
        }
    ) { node ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF101E27), RoundedCornerShape(12.dp))
                .border(
                    width = 1.dp,
                    color = if (node.selected) Color(0xFF39D5C8) else Color(0xFF36505E),
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            Handle(type = HandleType.TARGET, position = Position.LEFT, nodeId = node.id, id = "input")
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(node.data?.type?.family ?: "BLOCK", color = Color(0xFF39D5C8), fontSize = 9.sp)
                Text(node.data?.title ?: node.id, color = Color(0xFFE4EDF2), fontSize = 11.sp)
            }
            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 0.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                KotlinFlowGraphAdapter.sourcePortIds(flow, node.id).forEach { portId ->
                    Handle(
                        type = HandleType.SOURCE,
                        position = Position.RIGHT,
                        nodeId = node.id,
                        id = portId,
                        modifier = Modifier.offset(y = 0.dp)
                    )
                }
            }
        }
    }
}
