package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomationImportServiceTest {
    @Test fun preservesRecognizedFloBytesAndMetadata() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4C41466C)
                out.writeShort(114)
                out.writeByte(10)
                out.writeByte(1)
                out.writeByte(0)
            }
        }.toByteArray()
        val result = AutomationImportService.import("my-flow.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals(1, imported.header.topLevelObjectCount)
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), imported.originalBase64)
    }

    @Test fun routesAutomateJsonBlockGraphThroughCompatibilityAdapter() {
        val json = """{"formatVersion":3,"title":"JSON import","blocks":[{"id":"start","type":"flowBegin"}],"connections":[]}"""
        val result = AutomationImportService.import("flow.json", json.toByteArray())
        assertTrue(result is AutomationImportResult.AutomateJsonFlow)
        assertEquals("JSON import", (result as AutomationImportResult.AutomateJsonFlow).imported.flow.name)
    }

    @Test fun rejectsNativeFlowWithoutValidTriggerGraph() {
        val json = """{"format":"MAINO_FLOW","version":1,"id":"bad","name":"no trigger","nodes":[{"id":"n1","type":"LOG_EVENT","title":"Log"}],"connections":[]}"""
        val result = AutomationImportService.import("bad.maino.json", json.toByteArray())
        assertTrue(result is AutomationImportResult.Unsupported)
        assertTrue((result as AutomationImportResult.Unsupported).message.contains("trigger", ignoreCase = true))
    }

    @Test fun acceptsValidatedNativeFlow() {
        val trigger = AutomationNode(type = AutomationBlockType.WIFI_CONNECTED)
        val end = AutomationNode(type = AutomationBlockType.END)
        val flow = AutomationFlow(name = "valid", nodes = listOf(trigger, end), connections = listOf(AutomationConnection(trigger.id, "NEXT", end.id)))
        val result = AutomationImportService.import("valid.maino.json", AutomationFlowCodec.encode(flow).toByteArray())
        assertTrue(result is AutomationImportResult.NativeFlow)
    }

    @Test fun rejectsFilesOverFiveMegabytes() {
        val result = AutomationImportService.import("large.json", ByteArray(5 * 1024 * 1024 + 1))
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun rejectsInvalidFloFile() {
        val result = AutomationImportService.import("broken.flo", byteArrayOf(1, 2, 3, 4))
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun preservesUnknownNativeBlockTypeAsOpaque() {
        val json = """{"format":"MAINO_FLOW","version":1,"id":"f","name":"unknown","nodes":[{"id":"n","type":"FUTURE_BLOCK_999","title":"Future","config":{"x":"1"}}],"connections":[]}"""
        val flow = AutomationFlowCodec.decode(json)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, flow.nodes.single().type)
        assertEquals("FUTURE_BLOCK_999", flow.nodes.single().config["unmappedType"])
        assertEquals("1", flow.nodes.single().config["x"])
    }
    @Test fun rejectsMalformedHeaderVarintInsteadOfTruncating() {
        val bytes = byteArrayOf(
            0x4c, 0x41, 0x46, 0x6c, 0x00, 0x72,
            0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(),
            0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(),
            0x80.toByte(), 0x02
        )
        val result = AutomationImportService.import("malformed.flo", bytes)
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    @Test fun decodesFloWhenVerifiedSchemaIsProvided() {
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(35)
        writer.writeSVar64(0)
        writer.writeUVarInt(1)
        writer.writeSVar32(1001)
        val schema = FloWireSchema(
            mapOf(1001 to FloWireSchemaEntry(1001, "TestSingleton", FloWireSchemaEntry.Kind.SINGLETON))
        )
        val result = AutomationImportService.importWithFloSchema("fixture.flo", writer.toByteArray(), schema)
        assertTrue(result is AutomationImportResult.AutomateFloDecoded)
        val decoded = result as AutomationImportResult.AutomateFloDecoded
        assertEquals(1, decoded.decoded.decodedObjectCount)
        assertTrue("Singleton objects are not editable statement blocks", decoded.graph.blocks.isEmpty())
        assertEquals(1, decoded.flow.nodes.size)
        assertEquals(AutomationBlockType.OPAQUE_IMPORTED, decoded.flow.nodes.single().type)
    }

    @Test fun preservesFloBytesWhenProvidedSchemaCannotDecodePayload() {
        val writer = FloBinaryWriter()
        writer.writeI32(0x4c41466c)
        writer.writeU16(114)
        writer.writeSVar64(5)
        writer.writeUVarInt(1)
        writer.writeSVar32(9999)
        val bytes = writer.toByteArray()
        val emptySchema = FloWireSchema(emptyMap())
        val result = AutomationImportService.importWithFloSchema("unknown.flo", bytes, emptySchema)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val preserved = result as AutomationImportResult.AutomateFloRecognized
        assertTrue(preserved.message.contains("Original bytes were preserved"))
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), preserved.originalBase64)
    }

    @Test fun refusesSchemaDecodeWithoutByteExactRoundTrip() {
        val payload = FloBinaryWriter().also { it.writeSVar32(1001) }.toByteArray()
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(0x4c41466c)
                out.writeShort(114)
                out.writeByte(0x80)
                out.writeByte(0x00) // non-canonical two-byte encoding of unsigned zero
                out.writeByte(1)
                out.write(payload)
            }
        }.toByteArray()
        val schema = FloWireSchema(
            mapOf(1001 to FloWireSchemaEntry(1001, "TestSingleton", FloWireSchemaEntry.Kind.SINGLETON))
        )
        val result = AutomationImportService.importWithFloSchema("noncanonical.flo", bytes, schema)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        assertTrue((result as AutomationImportResult.AutomateFloRecognized).message.contains("reproduce the original bytes exactly"))
    }

}
