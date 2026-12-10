package com.maino.evolve.automation

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap

/**
 * Experimental, isolated decoder prototype for exploring a subset of v114 objects.
 *
 * This implementation is NOT enabled by the production import registry. Its
 * synthetic unit fixtures do not establish compatibility with authentic
 * Automate-generated files. Do not call it from production import paths until
 * every supported serializer is verified against real fixtures.
 */
internal object AutomateFloGraphDecoder {
    private const val VERSION = 114
    private const val MAX_OBJECTS = 10_000
    private const val MAX_GRAPH_DEPTH = 512

    private class FloObject(val typeId: Int) {
        var statementId: Long = 0
        var cellX: Long = 0
        var cellY: Long = 0
        var next: FloObject? = null
        var positive: FloObject? = null
        var negative: FloObject? = null
        var continuity: FloObject? = null
        var title: String = ""
        var hidden: Boolean = false
        var parallel: Boolean = false
        var text: String? = null
        var number: Double? = null
        var boolean: Boolean? = null
        var ssid: FloObject? = null
        var bssid: FloObject? = null
        var variables: List<FloObject?> = emptyList()
        var state: FloObject? = null
        var wakeup: FloObject? = null
        var duration: FloObject? = null
    }

    fun decode(bytes: ByteArray, flowNameFallback: String = "Imported Automate flow"): AutomationFlow {
        val header = AutomateFloHeaderReader.read(bytes)
        require(header.version == VERSION) {
            "Automate .flo v${header.version} has no enabled block schema. Original bytes were preserved."
        }
        require(header.topLevelObjectCount == 1) {
            "Only the verified single-entry FlowBeginning envelope is currently supported."
        }
        val reader = AutomateFloBinaryReader(bytes)
        reader.readBytes(6) // magic + version, already validated by the header reader
        val nextStatementId = reader.readSignedVarInt()
        val topCount = reader.readUnsignedVarInt()
        require(topCount == 1uL) { "Unexpected top-level Automate object count." }

        val objects = mutableListOf<FloObject>()
        fun readObject(depth: Int = 0): FloObject? {
            require(depth <= MAX_GRAPH_DEPTH) { "Automate object graph exceeds the nesting limit." }
            val typeId = reader.readSignedVarInt()
            if (typeId == 0L) return null
            if (typeId < 0L) {
                val index = -typeId - 1L
                require(index >= 0 && index < objects.size.toLong()) {
                    "Invalid Automate object back-reference $index."
                }
                return objects[index.toInt()]
            }
            require(typeId <= Int.MAX_VALUE) { "Automate object type ID is out of range." }
            require(objects.size < MAX_OBJECTS) { "Automate object graph exceeds the object limit." }
            val obj = FloObject(typeId.toInt())
            objects += obj // register before fields, matching Automate's object table semantics
            fun readUtf(): String = reader.readModifiedUtf8()
            fun readByteBoolean(): Boolean = reader.readUnsignedByte() != 0
            fun readActionHeader() {
                obj.statementId = reader.readSignedVarInt()
                obj.cellX = reader.readSignedVarInt()
                obj.cellY = reader.readSignedVarInt()
                obj.next = readObject(depth + 1)
            }
            fun readDecisionHeader() {
                obj.statementId = reader.readSignedVarInt()
                obj.cellX = reader.readSignedVarInt()
                obj.cellY = reader.readSignedVarInt()
                obj.positive = readObject(depth + 1)
                obj.negative = readObject(depth + 1)
                obj.continuity = readObject(depth + 1)
            }
            when (obj.typeId) {
                1072 -> {
                    readActionHeader()
                    obj.title = readUtf()
                    obj.hidden = readByteBoolean()
                    obj.parallel = readByteBoolean()
                    readObject(depth + 1) // varPayload, not required for supported graph conversion
                    readObject(depth + 1) // varFiberUri
                }
                1046 -> {
                    readActionHeader()
                    obj.continuity = readObject(depth + 1)
                    obj.wakeup = readObject(depth + 1)
                    obj.duration = readObject(depth + 1)
                    require(obj.duration == null || obj.duration?.number != null) {
                        "Delay duration is not a verified numeric literal."
                    }
                }
                1147 -> readDecisionHeader()
                1146 -> {
                    readDecisionHeader()
                    obj.ssid = readObject(depth + 1)
                    obj.bssid = readObject(depth + 1)
                    obj.variables = (0 until 6).map { readObject(depth + 1) }
                }
                1149 -> {
                    readActionHeader()
                    obj.state = readObject(depth + 1)
                }
                106 -> obj.text = readUtf()
                102 -> obj.text = readUtf()
                104 -> obj.number = ByteBuffer.wrap(reader.readBytes(8)).order(ByteOrder.BIG_ENDIAN).double
                1 -> obj.boolean = readByteBoolean()
                else -> throw IllegalArgumentException(
                    "Unsupported Automate block/object type ID ${obj.typeId}; original .flo remains preserved."
                )
            }
            return obj
        }

        val root = readObject() ?: throw IllegalArgumentException("Automate flow has no entry block.")
        require(root.typeId == 1072) { "The top-level Automate object is not FlowBeginning (type 1072)." }
        reader.requireFullyConsumed()

        val nodes = mutableListOf<AutomationNode>()
        val edges = mutableListOf<AutomationConnection>()
        val ids = IdentityHashMap<FloObject, String>()
        val visited = java.util.Collections.newSetFromMap(IdentityHashMap<FloObject, Boolean>())

        fun nodeFor(obj: FloObject): AutomationNode {
            ids[obj]?.let { existing -> return nodes.first { it.id == existing } }
            val id = "automate-${obj.statementId}"
            require(nodes.none { it.id == id }) { "Duplicate Automate statement ID ${obj.statementId}." }
            val (type, title, config) = when (obj.typeId) {
                1072 -> Triple(
                    AutomationBlockType.TRIGGER,
                    obj.title.ifBlank { "Flow beginning" },
                    mapOf("automateTypeId" to "1072", "hidden" to obj.hidden.toString(), "parallel" to obj.parallel.toString())
                )
                1046 -> Triple(
                    AutomationBlockType.WAIT,
                    "Delay",
                    mapOf("automateTypeId" to "1046", "durationSeconds" to (obj.duration?.number?.toString() ?: "0"))
                )
                1147 -> Triple(
                    AutomationBlockType.CHECK_NETWORK,
                    "Wi-Fi enabled?",
                    mapOf("automateTypeId" to "1147")
                )
                1146 -> Triple(
                    AutomationBlockType.CHECK_WIFI_SSID,
                    "Wi-Fi network connected?",
                    buildMap {
                        put("automateTypeId", "1146")
                        obj.ssid?.text?.let { put("ssid", it) }
                        obj.bssid?.text?.let { put("bssid", it) }
                        obj.variables.forEachIndexed { index, variable ->
                            variable?.text?.let { put("outputVariable$index", it) }
                        }
                    }
                )
                1149 -> Triple(
                    AutomationBlockType.ACTION,
                    "Set Wi-Fi state",
                    mapOf(
                        "automateTypeId" to "1149",
                        "state" to (obj.state?.let { it.number?.let { n -> n != 0.0 } ?: it.boolean }?.toString() ?: "unknown")
                    )
                )
                else -> throw IllegalArgumentException("Unsupported block type ID ${obj.typeId}.")
            }
            val node = AutomationNode(id = id, type = type, title = title, config = config)
            ids[obj] = id
            nodes += node
            return node
        }

        fun walk(obj: FloObject?, depth: Int = 0) {
            if (obj == null) return
            require(depth <= MAX_GRAPH_DEPTH) { "Automate graph traversal exceeds the depth limit." }
            if (!visited.add(obj)) return
            val source = nodeFor(obj)
            fun connect(port: String, target: FloObject?) {
                if (target != null) {
                    val destination = nodeFor(target)
                    edges += AutomationConnection(source.id, port, destination.id)
                    walk(target, depth + 1)
                }
            }
            when (obj.typeId) {
                1072, 1046, 1149 -> connect("NEXT", obj.next)
                1147, 1146 -> {
                    connect("YES", obj.positive)
                    connect("NO", obj.negative)
                }
            }
        }
        walk(root)
        require(nodes.isNotEmpty()) { "No supported Automate blocks were decoded." }
        return AutomationFlow(
            name = root.title.ifBlank { flowNameFallback },
            nodes = nodes,
            connections = edges,
            sourceFormat = "LLAMALAB_FLO_DECODED_V114",
            sourceVersion = VERSION.toString(),
            variables = mapOf("automateNextStatementId" to nextStatementId.toString())
        )
    }
}
