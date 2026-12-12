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

    @Test fun rejectsMalformedUtf8InsteadOfReplacingInvalidBytes() {
        val result = AutomationImportService.import("broken.json", byteArrayOf(0xC3.toByte(), 0x28))
        assertTrue(result is AutomationImportResult.Unsupported)
        assertTrue((result as AutomationImportResult.Unsupported).message.contains("UTF-8"))
    }

    @Test fun rejectsJsonPayloadAboveDedicatedParsingLimit() {
        val result = AutomationImportService.import(
            "large.json",
            ByteArray(AutomationImportService.MAX_JSON_IMPORT_BYTES + 1) { 0x20 }
        )
        assertTrue(result is AutomationImportResult.Unsupported)
        assertTrue((result as AutomationImportResult.Unsupported).message.contains("2 MB"))
    }
}
