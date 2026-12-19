package com.maino.evolve.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maino.evolve.automation.AutomationConnection
import com.maino.evolve.automation.AutomationNode
import kotlin.math.roundToInt

/**
 * Draggable graph surface. Node coordinates are persisted in the flow config;
 * connectors are rendered from the same graph model used by validation and
 * simulation. Output ports can be connected directly on the canvas; detailed
 * block parameters and validation remain in AutomationStudio.
 */
@Composable
fun AutomationGraphCanvas(
    nodes: List<AutomationNode>,
    connections: List<AutomationConnection>,
    pendingConnection: Pair<String, String>?,
    onOutputPortSelected: (String, String) -> Unit,
    onNodeTargetSelected: (String) -> Unit,
    onNodePositionChanged: (String, Float, Float) -> Unit
) {
    val density = LocalDensity.current
    val positions = remember { mutableStateMapOf<String, Offset>() }
    val nodeIds = nodes.map { it.id }
    val zoom = remember { mutableStateOf(1f) }
    val pan = remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        zoom.value = (zoom.value * zoomChange).coerceIn(0.65f, 1.8f)
        pan.value = Offset(pan.value.x + panChange.x, pan.value.y + panChange.y)
    }
    val canvasHeight = (nodes.size * 124 + 100).coerceAtLeast(280).dp

    LaunchedEffect(nodeIds) {
        nodes.forEachIndexed { index, node ->
            if (positions[node.id] == null) {
                val savedX = node.config["canvasX"]?.toFloatOrNull()
                val savedY = node.config["canvasY"]?.toFloatOrNull()
                positions[node.id] = Offset(savedX ?: 16f, savedY ?: (16f + index * 116f))
            }
        }
        positions.keys.toList().filter { it !in nodeIds }.forEach(positions::remove)
    }

    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(canvasHeight)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0A131B))
            .transformable(transformState)
    ) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        val indexById = nodes.mapIndexed { index, node -> node.id to index }.toMap()

        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.value
                scaleY = zoom.value
                translationX = pan.value.x
                translationY = pan.value.y
            }
        ) {
        Canvas(Modifier.fillMaxSize()) {
            connections.forEach { edge ->
                val fromIndex = indexById[edge.fromNodeId] ?: return@forEach
                val toIndex = indexById[edge.toNodeId] ?: return@forEach
                val from = positions[edge.fromNodeId] ?: Offset(16f, 16f + fromIndex * 116f)
                val to = positions[edge.toNodeId] ?: Offset(16f, 16f + toIndex * 116f)
                val start = Offset(
                    with(density) { (from.x + NODE_WIDTH_DP).dp.toPx() },
                    with(density) { (from.y + NODE_HEIGHT_DP / 2f).dp.toPx() }
                )
                val finish = Offset(
                    with(density) { to.x.dp.toPx() },
                    with(density) { (to.y + NODE_HEIGHT_DP / 2f).dp.toPx() }
                )
                val middle = (start.x + finish.x) / 2f
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    lineTo(middle, start.y)
                    lineTo(middle, finish.y)
                    lineTo(finish.x, finish.y)
                }
                drawPath(path, Color(0xFF39D5C8), style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 2.dp.toPx() }))
                drawCircle(Color(0xFF39D5C8), radius = with(density) { 4.dp.toPx() }, center = finish)
            }
        }

        nodes.forEachIndexed { index, node ->
            val fallback = Offset(16f, 16f + index * 116f)
            val position = positions[node.id] ?: fallback
            val tint = when (node.type.family) {
                "TRIGGER" -> Color(0xFF174D4A)
                "CONDITION", "CONTROL" -> Color(0xFF263C58)
                "ACTION" -> Color(0xFF3D3524)
                "PRIVILEGED" -> Color(0xFF522F34)
                else -> Color(0xFF26313A)
            }
            Card(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            with(density) { position.x.dp.roundToPx() },
                            with(density) { position.y.dp.roundToPx() }
                        )
                    }
                    .width(NODE_WIDTH_DP.dp)
                    .heightIn(min = NODE_HEIGHT_DP.dp)
                    .clickable(enabled = pendingConnection != null) { onNodeTargetSelected(node.id) }
                    .pointerInput(node.id, widthDp, heightDp) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val current = positions[node.id] ?: fallback
                                val nextX = (current.x + with(density) { dragAmount.x.toDp().value })
                                    .coerceIn(0f, (widthDp - NODE_WIDTH_DP).coerceAtLeast(0f))
                                val nextY = (current.y + with(density) { dragAmount.y.toDp().value })
                                    .coerceIn(0f, (heightDp - NODE_HEIGHT_DP).coerceAtLeast(0f))
                                positions[node.id] = Offset(nextX, nextY)
                            },
                            onDragEnd = {
                                val current = positions[node.id] ?: fallback
                                onNodePositionChanged(node.id, current.x, current.y)
                            }
                        )
                    },
                colors = CardDefaults.cardColors(containerColor = tint),
                shape = RoundedCornerShape(10.dp)
            ) {
                androidx.compose.foundation.layout.Column(Modifier.padding(9.dp)) {
                    Text(node.type.family + " · " + node.type.name, color = Color(0xFF8DE6C5), fontSize = 9.sp)
                    Text(node.title, color = Color(0xFFE0E8ED), fontSize = 11.sp, maxLines = 2)
                    Text(node.id.take(8), color = Color(0xFF91A3AE), fontSize = 8.sp)
                    val outputPorts = when (node.type) {
                        com.maino.evolve.automation.AutomationBlockType.END -> emptyList()
                        com.maino.evolve.automation.AutomationBlockType.CONDITION,
                        com.maino.evolve.automation.AutomationBlockType.BRANCH,
                        com.maino.evolve.automation.AutomationBlockType.CHECK_NETWORK,
                        com.maino.evolve.automation.AutomationBlockType.CHECK_BATTERY,
                        com.maino.evolve.automation.AutomationBlockType.CHECK_CHARGING,
                        com.maino.evolve.automation.AutomationBlockType.CHECK_WIFI_SSID,
                        com.maino.evolve.automation.AutomationBlockType.CHECK_TIME_RANGE -> listOf("YES", "NO")
                        com.maino.evolve.automation.AutomationBlockType.LOOP -> listOf("NEXT", "ERROR")
                        com.maino.evolve.automation.AutomationBlockType.FOR_EACH -> listOf("DO", "OK")
                        else -> listOf("NEXT")
                    }
                    androidx.compose.foundation.layout.Row {
                        outputPorts.forEach { port ->
                            Text(
                                if (pendingConnection == (node.id to port)) "● " + port else port,
                                modifier = Modifier.clickable { onOutputPortSelected(node.id, port) }.padding(horizontal = 5.dp, vertical = 2.dp),
                                color = if (pendingConnection == (node.id to port)) Color(0xFF8DE6C5) else Color(0xFF91A3AE),
                                fontSize = 8.sp
                            )
                        }
                    }
                }
            }
        }
        }
        Text(
            "RESET VIEW",
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                .background(Color(0xCC101A23), RoundedCornerShape(6.dp))
                .clickable { zoom.value = 1f; pan.value = Offset.Zero }
                .padding(horizontal = 7.dp, vertical = 4.dp),
            color = Color(0xFF8DE6C5),
            fontSize = 8.sp
        )
    }
}

private const val NODE_WIDTH_DP = 210f
private const val NODE_HEIGHT_DP = 100f
