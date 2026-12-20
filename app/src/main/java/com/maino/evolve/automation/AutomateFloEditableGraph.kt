package com.maino.evolve.automation

import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.abs

/** A statement projected from the raw Automate object graph for editor display. */
internal data class FloEditableBlock(
    val id: String,
    val typeId: Int,
    val x: Int,
    val y: Int,
    val raw: FloObjectNode
)

/** A connection is the original schema field, not a guessed generic next edge. */
internal data class FloEditableConnection(
    val fromStatementId: String,
    val port: String,
    val toStatementId: String
)

/**
 * Loss-minimising editable projection of AutomateWebBuilder's raw-graph model.
 *
 * The decoder's object table is used to resolve back-references to object identity
 * before editing. This lets the existing schema-driven encoder regenerate valid
 * back-references after a connection or block position changes, while retaining
 * every field MAINO does not understand. Unknown blocks remain raw data.
 */
internal class AutomateFloEditableGraph private constructor(
    private val schema: FloWireSchema,
    private var decoded: FloDecodedFlow,
    private val nodesById: LinkedHashMap<String, FloObjectNode>,
    var blocks: List<FloEditableBlock>,
        private set,
    var connections: List<FloEditableConnection>,
        private set,
    var topLevelStatementIds: List<String>,
        private set
) {
    fun moveBlock(statementId: String, x: Int, y: Int) {
        require(abs(x.toLong()) <= MAX_CELL && abs(y.toLong()) <= MAX_CELL) {
            "Automate block position is outside the supported grid range."
        }
        val node = nodesById[statementId]
            ?: throw IllegalArgumentException("Unknown Automate statement ID: $statementId")
        val entry = schema.entries[node.typeId] ?: error("Missing schema for statement type ${node.typeId}.")
        setCoordinate(node, entry, "_x", x)
        setCoordinate(node, entry, "_y", y)
        refreshBlocks()
    }

    /** Connects or disconnects a verified statement-reference field. */
    fun setConnection(fromStatementId: String, port: String, toStatementId: String?) {
        val source = nodesById[fromStatementId]
            ?: throw IllegalArgumentException("Unknown source statement ID: $fromStatementId")
        val target = toStatementId?.let { nodesById[it]
            ?: throw IllegalArgumentException("Unknown target statement ID: $it") }
        val operation = schema.entries[source.typeId]?.operations?.singleOrNull { it.field == port }
            ?: throw IllegalArgumentException("Unknown Automate connection port '$port'.")
        require(operation.kind == FloWireOp.Kind.OBJECT && operation.cast == "statement") {
            "Field '$port' is not a verified Automate statement connection."
        }
        source.fields[port] = target
        refreshConnections()
    }

    /** Reorders only the original top-level statements; no hidden root values are discarded. */
    fun reorderTopLevel(statementIds: List<String>) {
        require(statementIds.size == topLevelStatementIds.size &&
            statementIds.toSet() == topLevelStatementIds.toSet()) {
            "Top-level reordering must contain every original statement exactly once."
        }
        topLevelStatementIds = statementIds.toList()
        decoded = decoded.copy(statements = statementIds.map { nodesById.getValue(it) })
    }

    /** Encodes the edited graph using the same versioned schema as the decoder. */
    fun encode(): ByteArray = AutomateFloObjectGraphEncoder(schema).encode(decoded)

    private fun setCoordinate(node: FloObjectNode, entry: FloWireSchemaEntry, field: String, value: Int) {
        val operation = entry.operations.singleOrNull { it.field == field }
            ?: throw IllegalArgumentException("Automate statement type ${node.typeId} has no $field field.")
        node.fields[field] = when (operation.kind) {
            FloWireOp.Kind.SVAR32, FloWireOp.Kind.I32 -> value
            FloWireOp.Kind.SVAR64, FloWireOp.Kind.I64 -> value.toLong()
            else -> throw IllegalArgumentException("Automate coordinate $field is not a verified integer field.")
        }
    }

    private fun refreshBlocks() {
        blocks = nodesById.map { (id, node) ->
            FloEditableBlock(
                id = id,
                typeId = node.typeId,
                x = (node.fields["_x"] as Number).toInt(),
                y = (node.fields["_y"] as Number).toInt(),
                raw = node
            )
        }
    }

    private fun refreshConnections() {
        connections = nodesById.mapNotNull { (fromId, node) ->
            val entry = schema.entries[node.typeId] ?: return@mapNotNull null
            entry.operations.asSequence()
                .filter { it.kind == FloWireOp.Kind.OBJECT && it.cast == "statement" }
                .mapNotNull { operation ->
                    val target = node.fields[operation.field] as? FloObjectNode ?: return@mapNotNull null
                    val toId = (target.fields["_id"] as? Number)?.toLong()?.toString()
                        ?: return@mapNotNull null
                    if (toId !in nodesById) null
                    else FloEditableConnection(fromId, operation.field, toId)
                }.toList()
        }.flatten()
    }

    companion object {
        private const val MAX_CELL = 1_000_000L

        fun project(decoded: FloDecodedFlow, schema: FloWireSchema): AutomateFloEditableGraph {
            require(decoded.objectTable.isNotEmpty()) {
                "Decoded .flo flow does not include its object table."
            }
            val visited = Collections.newSetFromMap(IdentityHashMap<FloObjectNode, Boolean>())

            fun resolve(value: Any?): Any? = when (value) {
                is FloBackReference -> {
                    val target = decoded.objectTable.getOrNull(value.objectIndex)
                        ?: throw IllegalArgumentException("Dangling Automate object back-reference #${value.objectIndex}.")
                    resolveNode(target)
                }
                is FloObjectNode -> resolveNode(value)
                is List<*> -> value.map(::resolve)
                is Triple<*, *, *> -> Triple(resolve(value.first), resolve(value.second), resolve(value.third))
                is Pair<*, *> -> Pair(resolve(value.first), resolve(value.second))
                is FloKeyValuePairs -> FloKeyValuePairs(value.values.map {
                    Triple(resolve(it.first), resolve(it.second), it.third)
                })
                is FloLegacyVarargsPair -> FloLegacyVarargsPair(resolve(value.first), resolve(value.second))
                is Map<*, *> -> value.entries.associate { it.key to resolve(it.value) }
                else -> value
            }

            fun unused() = Unit
            // Local recursive function is split into a late-bound lambda so cyclic
            // object graphs terminate while preserving node identity.
            lateinit var resolveNodeRef: (FloObjectNode) -> FloObjectNode
            resolveNodeRef = { node ->
                if (visited.add(node)) {
                    node.fields.keys.toList().forEach { key ->
                        node.fields[key] = resolve(node.fields[key])
                    }
                }
                node
            }
            // Rebind the node case to the identity-aware resolver.
            fun materializeNode(node: FloObjectNode): FloObjectNode = resolveNodeRef(node)

            decoded.objectTable.forEach(::materializeNode)
            val statements = decoded.statements.map(::resolve)
            val materialized = decoded.copy(statements = statements)
            val statementNodes = decoded.objectTable.filter { it.typeId >= FIRST_STATEMENT_TYPE }
            val nodesById = LinkedHashMap<String, FloObjectNode>()
            statementNodes.forEach { node ->
                val rawId = node.fields["_id"] as? Number
                    ?: throw IllegalArgumentException("Automate statement type ${node.typeId} has no numeric _id.")
                val id = rawId.toLong().toString()
                val x = node.fields["_x"] as? Number
                    ?: throw IllegalArgumentException("Automate statement $id has no numeric _x.")
                val y = node.fields["_y"] as? Number
                    ?: throw IllegalArgumentException("Automate statement $id has no numeric _y.")
                require(id.toLongOrNull()?.let { it >= 0L && it <= materialized.nextStatementId } == true) {
                    "Automate statement ID $id is outside the flow's next-statement range."
                }
                require(abs(x.toDouble()) <= MAX_CELL && abs(y.toDouble()) <= MAX_CELL) {
                    "Automate statement $id has an implausible grid position."
                }
                require(nodesById.put(id, node) == null) { "Duplicate Automate statement ID: $id" }
            }
            val topLevelIds = statements.mapNotNull { value ->
                val node = value as? FloObjectNode ?: return@mapNotNull null
                if (node.typeId < FIRST_STATEMENT_TYPE) null
                else (node.fields["_id"] as? Number)?.toLong()?.toString()
            }
            val graph = AutomateFloEditableGraph(
                schema = schema,
                decoded = materialized,
                nodesById = nodesById,
                blocks = emptyList(),
                connections = emptyList(),
                topLevelStatementIds = topLevelIds
            )
            graph.refreshBlocks()
            graph.refreshConnections()
            return graph
        }

        private const val FIRST_STATEMENT_TYPE = 1000
    }
}
