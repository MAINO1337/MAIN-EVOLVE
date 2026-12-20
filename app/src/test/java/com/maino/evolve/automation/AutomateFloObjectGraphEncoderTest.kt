package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomateFloObjectGraphEncoderTest {
    @Test fun decoderAndEncoderPreserveSyntheticGraphBytesExactly() {
        val schema = FloWireSchema(
            mapOf(
                1000 to FloWireSchemaEntry(
                    1000, "TestStatement", FloWireSchemaEntry.Kind.STRUCT,
                    listOf(
                        FloWireOp("label", FloWireOp.Kind.UTF),
                        FloWireOp("child", FloWireOp.Kind.OBJECT),
                        FloWireOp("childAgain", FloWireOp.Kind.OBJECT),
                        FloWireOp("futureField", FloWireOp.Kind.SVAR32, minVersion = 2)
                    )
                ),
                1001 to FloWireSchemaEntry(1001, "TestSingleton", FloWireSchemaEntry.Kind.SINGLETON)
            )
        )
        val original = FloBinaryWriter()
        original.writeI32(0x4c41466c)
        original.writeU16(2)
        original.writeSVar64(7)
        original.writeUVarInt(1)
        original.writeSVar32(1000)
        original.writeModifiedUtf8("fixture", false)
        original.writeSVar32(1001)
        original.writeSVar32(-2)
        original.writeSVar32(42)

        val decoded = AutomateFloObjectGraphDecoder(schema).decode(original.toByteArray())
        val encoded = AutomateFloObjectGraphEncoder(schema).encode(decoded)
        assertArrayEquals(original.toByteArray(), encoded)
    }

    @Test fun encoderRejectsForwardReferences() {
        val schema = FloWireSchema(emptyMap())
        val flow = FloDecodedFlow(1, 0, listOf(FloBackReference(0)))
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloObjectGraphEncoder(schema).encode(flow)
        }
    }
    @Test fun encodesRepeatedObjectIdentityAsBackReference() {
        val schema = FloWireSchema(
            mapOf(
                1000 to FloWireSchemaEntry(
                    1000, "Root", FloWireSchemaEntry.Kind.STRUCT,
                    listOf(
                        FloWireOp("first", FloWireOp.Kind.OBJECT),
                        FloWireOp("second", FloWireOp.Kind.OBJECT)
                    )
                ),
                1001 to FloWireSchemaEntry(1001, "Shared", FloWireSchemaEntry.Kind.SINGLETON)
            )
        )
        val shared = FloObjectNode(1001)
        val root = FloObjectNode(1000, linkedMapOf("first" to shared, "second" to shared))
        val bytes = AutomateFloObjectGraphEncoder(schema).encode(FloDecodedFlow(1, 0, listOf(root)))
        val decoded = AutomateFloObjectGraphDecoder(schema).decode(bytes)
        val decodedRoot = decoded.statements.single() as FloObjectNode
        assertEquals(FloBackReference(1), decodedRoot.fields["second"])
    }

}
