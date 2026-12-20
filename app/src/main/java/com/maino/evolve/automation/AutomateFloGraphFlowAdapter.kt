package com.maino.evolve.automation

import java.util.UUID

/**
 * Builds a review-only MAINO canvas projection from a schema-decoded .flo graph.
 *
 * LlamaLab statement semantics are deliberately not mapped to executable MAINO
 * actions. The original binary payload is retained so future semantic adapters
 * can reprocess it without losing unknown fields or unsupported block types.
 */
internal object AutomateFloGraphFlowAdapter {
    fun toReviewFlow(
        graph: AutomateFloEditableGraph,
        schema: FloWireSchema,
        filename: String,
        originalBase64: String,
        formatVersion: Int
    ): AutomationFlow {
        val topLevelRank = graph.topLevelStatementIds.withIndex().associate { it.value to it.index }
        val orderedBlocks = graph.blocks.sortedBy { block ->
            topLevelRank[block.id] ?: Int.MAX_VALUE
        }
        val tooLargeForCanvas = orderedBlocks.size > AutomationFlowCodec.MAX_BLOCKS
        val visibleBlocks = if (tooLargeForCanvas || orderedBlocks.isEmpty()) {
            listOf(
                AutomationNode(
                    id = "flo-source",
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    title = if (tooLargeForCanvas) "Automate graph exceeds canvas preview limit" else "Automate graph contains no recognized statement nodes",
                    config = mapOf(
                        "unmappedType" to "LLAMALAB_FLO_GRAPH",
                        "notExecutable" to "true",
                        "statementCount" to orderedBlocks.size.toString(),
                        "reason" to if (tooLargeForCanvas) "Canvas preview is limited to 250 statements; original bytes remain attached." else "No statement nodes were identified by the supplied schema."
                    )
                )
            )
        } else {
            orderedBlocks.map { block ->
                val className = schema.entries[block.typeId]?.className ?: "unknown"
                AutomationNode(
                    id = nodeId(block.id),
                    type = AutomationBlockType.OPAQUE_IMPORTED,
                    title = "Automate: $className (#${block.typeId})",
                    config = mapOf(
                        "unmappedType" to "AUTOMATE_TYPE_${block.typeId}",
                        "sourceStatementId" to block.id,
                        "sourceTypeId" to block.typeId.toString(),
                        "sourceClassName" to className.take(256),
                        "x" to block.x.toString(),
                        "y" to block.y.toString(),
                        "notExecutable" to "true",
                        "reviewOnly" to "true"
                    )
                )
            }
        }

        val visibleConnections = mutableListOf<AutomationConnection>()
        if (!tooLargeForCanvas && orderedBlocks.isNotEmpty()) {
            val visiblePorts = HashSet<Pair<String, String>>()
            graph.connections.take(AutomationFlowCodec.MAX_CONNECTIONS).forEach { edge ->
                val from = nodeId(edge.fromStatementId)
                val to = nodeId(edge.toStatementId)
                val port = normalizePort(edge.port)
                // Preserve the first visible connector for a normalized editor port.
                // The complete, lossless source graph remains in sourcePayload.
                if (edge.port.length <= 128 && visiblePorts.add(from to port)) {
                    visibleConnections += AutomationConnection(
                        fromNodeId = from,
                        fromPort = port,
                        toNodeId = to,
                        sourceBranch = edge.port
                    )
                }
            }
        }

        return AutomationFlow(
            id = UUID.nameUUIDFromBytes(
                ("maino-evolve-flo-review:" + originalBase64).toByteArray(Charsets.UTF_8)
            ).toString(),
            name = filename.removeSuffix(".flo").take(80).ifBlank { "Imported Automate flow" },
            nodes = visibleBlocks,
            connections = visibleConnections,
            variables = mapOf(
                "flo.topLevelStatementIds" to graph.topLevelStatementIds
                    .take(AutomationFlowCodec.MAX_BLOCKS).joinToString(","),
                "flo.topLevelOrderTruncated" to
                    (graph.topLevelStatementIds.size > AutomationFlowCodec.MAX_BLOCKS).toString(),
                "flo.decodedObjectCount" to graph.blocks.size.toString(),
                "flo.visibleConnectionCount" to visibleConnections.size.toString(),
                "flo.sourceConnectionCount" to graph.connections.size.toString()
            ),
            constraints = listOf(
                "SOURCE_AUTOMATE_FLO",
                "IMPORT_ONLY",
                "OPAQUE_BLOCKS_NON_EXECUTABLE",
                "ORIGINAL_BINARY_BYTES_PRESERVED",
                "REQUIRES_SEMANTIC_MAPPING_AND_EXPLICIT_APPROVAL"
            ),
            sourceFormat = "LLAMALAB_FLO_OPAQUE_GRAPH",
            sourceVersion = formatVersion.toString(),
            sourcePayload = originalBase64
        )
    }

    private fun nodeId(statementId: String) = "flo-statement-$statementId"

    private fun normalizePort(sourcePort: String): String = when (sourcePort.lowercase()) {
        "yes", "true", "ontrue", "success" -> "YES"
        "no", "false", "onfalse" -> "NO"
        "error", "onerror", "failure" -> "ERROR"
        else -> "NEXT"
    }
}
