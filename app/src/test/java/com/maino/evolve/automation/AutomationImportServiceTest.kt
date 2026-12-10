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
            }
        }.toByteArray()
        val result = AutomationImportService.import("my-flow.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertEquals(1, imported.header.topLevelObjectCount)
        assertEquals(bytes.size, imported.inspection.byteSize)
        assertEquals(java.util.Base64.getEncoder().encodeToString(bytes), imported.originalBase64)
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
}
