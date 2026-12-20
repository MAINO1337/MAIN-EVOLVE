package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class AutomateFloObjectGraphDecoderTest {
    @Test fun decodesVersionedStructAndObjectBackReference() {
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
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(2)
        writer.writeSVar64(7)
        writer.writeUVarInt(1)
        writer.writeSVar32(1000)
        writer.writeModifiedUtf8("fixture", false)
        writer.writeSVar32(1001)
        writer.writeSVar32(-2) // second object already decoded: zero-based object index 1
        writer.writeSVar32(42)

        val decoded = AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray())
        val root = decoded.statements.single() as FloObjectNode
        assertEquals(2, decoded.formatVersion)
        assertEquals(7L, decoded.nextStatementId)
        assertEquals("fixture", root.fields["label"])
        assertEquals(42, root.fields["futureField"])
        assertEquals(1001, (root.fields["child"] as FloObjectNode).typeId)
        assertEquals(FloBackReference(1), root.fields["childAgain"])
    }

    @Test fun skipsFieldsOutsideTheFileFormatVersion() {
        val schema = FloWireSchema(
            mapOf(1000 to FloWireSchemaEntry(
                1000, "Versioned", FloWireSchemaEntry.Kind.STRUCT,
                listOf(
                    FloWireOp("old", FloWireOp.Kind.SVAR32),
                    FloWireOp("new", FloWireOp.Kind.SVAR32, minVersion = 5)
                )
            ))
        )
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(4)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(1000)
        writer.writeSVar32(9)

        val node = AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray()).statements.single() as FloObjectNode
        assertEquals(9, node.fields["old"])
        assertFalse(node.fields.containsKey("new"))
    }

    @Test fun rejectsUnknownTypeRatherThanGuessingPayloadLayout() {
        val schema = FloWireSchema(emptyMap())
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(1)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(1999)
        val failure = assertThrows(FloDecodeException::class.java) {
            AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray())
        }
        assertEquals(1, failure.formatVersion)
        assertEquals(1999, failure.trail.single().typeId)
        assertEquals("<unknown>", failure.trail.single().className)
        assertEquals(8, failure.trail.single().byteOffset)
        assertTrue(failure.message.orEmpty().contains("Unknown Automate .flo object type ID 1999"))
    }

    @Test fun includesRecentObjectTrailWhenAFieldPayloadIsTruncated() {
        val schema = FloWireSchema(
            mapOf(1000 to FloWireSchemaEntry(
                1000, "TestStatement", FloWireSchemaEntry.Kind.STRUCT,
                listOf(FloWireOp("label", FloWireOp.Kind.UTF))
            ))
        )
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(1)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(1000) // Deliberately omit the string length and payload.

        val failure = assertThrows(FloDecodeException::class.java) {
            AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray())
        }
        assertEquals("TestStatement", failure.trail.single().className)
        assertEquals(8, failure.trail.single().byteOffset)
        assertTrue(failure.message.orEmpty().contains("last objects read"))
    }

    @Test fun rejectsDanglingBackReferences() {
        val schema = FloWireSchema(emptyMap())
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(1)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(-1)
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray())
        }
    }

    @Test fun rejectsTrailingBytes() {
        val schema = FloWireSchema(
            mapOf(1001 to FloWireSchemaEntry(1001, "Singleton", FloWireSchemaEntry.Kind.SINGLETON))
        )
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(1)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(1001)
        writer.writeU8(0x55)
        assertThrows(IllegalArgumentException::class.java) {
            AutomateFloObjectGraphDecoder(schema).decode(writer.toByteArray())
        }
    }
}
