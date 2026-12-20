package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomateFloEditableGraphTest {
    private val schema = FloWireSchema(
        mapOf(
            1000 to statementEntry(1000),
            1001 to statementEntry(1001)
        )
    )

    private fun statementEntry(id: Int) = FloWireSchemaEntry(
        id,
        "example.Statement$id",
        FloWireSchemaEntry.Kind.STRUCT,
        listOf(
            FloWireOp("_id", FloWireOp.Kind.SVAR64),
            FloWireOp("_x", FloWireOp.Kind.SVAR32),
            FloWireOp("_y", FloWireOp.Kind.SVAR32),
            FloWireOp("next", FloWireOp.Kind.OBJECT, cast = "statement"),
            FloWireOp("opaqueLabel", FloWireOp.Kind.UTF)
        )
    )

    private fun fixture(): ByteArray {
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(1)
        writer.writeSVar64(1)
        writer.writeUVarInt(3)
        writer.writeSVar32(1000)
        writer.writeSVar64(0)
        writer.writeSVar32(1)
        writer.writeSVar32(2)
        writer.writeSVar32(1001)
        // Object fields are serialized depth-first: finish statement 1 before
        // continuing statement 0's remaining fields.
        writer.writeSVar64(1)
        writer.writeSVar32(3)
        writer.writeSVar32(4)
        writer.writeSVar32(0)
        writer.writeModifiedUtf8("also-preserve", false)
        writer.writeModifiedUtf8("preserve-me", false)
        writer.writeSVar32(0) // Preserve a non-statement top-level value.
        writer.writeSVar32(-2) // The final top-level item references statement 1.
        return writer.toByteArray()
    }

    @Test fun projectsStatementPortsAndResolvesBackReferencesByIdentity() {
        val decoded = AutomateFloObjectGraphDecoder(schema).decode(fixture())
        val graph = AutomateFloEditableGraph.project(decoded, schema)

        assertEquals(listOf("0", "1"), graph.topLevelStatementIds)
        assertEquals(2, graph.blocks.size)
        assertEquals(listOf(FloEditableConnection("0", "next", "1")), graph.connections)
        assertEquals("also-preserve", graph.blocks.single { it.id == "1" }.raw.fields["opaqueLabel"])
    }

    @Test fun editsPositionsAndPortsThenReencodesValidGraph() {
        val graph = AutomateFloEditableGraph.project(
            AutomateFloObjectGraphDecoder(schema).decode(fixture()),
            schema
        )
        graph.moveBlock("0", 10, 20)
        graph.setConnection("0", "next", null)
        graph.reorderTopLevel(listOf("1", "0"))

        val redecoded = AutomateFloObjectGraphDecoder(schema).decode(graph.encode())
        val edited = AutomateFloEditableGraph.project(redecoded, schema)

        assertEquals(listOf("1", "0"), edited.topLevelStatementIds)
        assertNull(redecoded.statements[1])
        assertEquals("1", ((redecoded.statements[0] as FloObjectNode).fields["_id"] as Number).toLong().toString())
        assertEquals("0", ((redecoded.statements[2] as FloObjectNode).fields["_id"] as Number).toLong().toString())
        assertEquals(10, edited.blocks.single { it.id == "0" }.x)
        assertEquals(20, edited.blocks.single { it.id == "0" }.y)
        assertTrue(edited.connections.isEmpty())
        assertEquals("preserve-me", edited.blocks.single { it.id == "0" }.raw.fields["opaqueLabel"])
        assertEquals("also-preserve", edited.blocks.single { it.id == "1" }.raw.fields["opaqueLabel"])
    }

    @Test fun createsReviewOnlyCanvasFlowAndPreservesOriginalBinaryPayload() {
        val decoded = AutomateFloObjectGraphDecoder(schema).decode(fixture())
        val graph = AutomateFloEditableGraph.project(decoded, schema)
        val original = java.util.Base64.getEncoder().encodeToString(fixture())
        val flow = AutomateFloGraphFlowAdapter.toReviewFlow(
            graph, schema, "BingoNight.flo", original, decoded.formatVersion
        )

        assertEquals(2, flow.nodes.size)
        assertTrue(flow.nodes.all { it.type == AutomationBlockType.OPAQUE_IMPORTED })
        assertEquals("LLAMALAB_FLO_OPAQUE_GRAPH", flow.sourceFormat)
        assertEquals(original, flow.sourcePayload)
        assertEquals("0,1", flow.variables["flo.topLevelStatementIds"])
        assertEquals(1, flow.connections.size)
        assertEquals("next", flow.connections.single().sourceBranch)
        assertTrue(flow.constraints.contains("IMPORT_ONLY"))
        assertTrue(flow.constraints.contains("OPAQUE_BLOCKS_NON_EXECUTABLE"))
        assertFalse(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun refusesToTreatArbitraryObjectFieldsAsConnectionPorts() {
        val graph = AutomateFloEditableGraph.project(
            AutomateFloFloFixture.decode(schema, fixture()), schema
        )
        assertThrows(IllegalArgumentException::class.java) {
            graph.setConnection("0", "opaqueLabel", "1")
        }
    }
}

private object AutomateFloFloFixture {
    fun decode(schema: FloWireSchema, bytes: ByteArray) =
        AutomateFloObjectGraphDecoder(schema).decode(bytes)
}
