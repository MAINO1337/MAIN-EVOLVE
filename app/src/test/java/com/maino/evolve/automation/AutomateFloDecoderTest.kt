package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloDecoderTest {
    @Test fun decodesVerifiedFlowBeginningToStopAppSubset() {
        val bytes = sampleFlowBeginningToAppKill()
        val flow = AutomateFloDecoder.decode(bytes, "Sample flow")
        assertEquals("Sample flow", flow.name)
        assertEquals(2, flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, flow.nodes[0].type)
        assertEquals(AutomationBlockType.APP_KILL, flow.nodes[1].type)
        assertEquals("com.example.targetapp", flow.nodes[1].config["packageName"])
        assertEquals(1, flow.connections.size)
        assertEquals(flow.nodes[0].id, flow.connections.single().fromNodeId)
        assertEquals(flow.nodes[1].id, flow.connections.single().toNodeId)
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun unsupportedBlockIsNotGuessed() {
        val bytes = sampleWithUnsupportedBlock(9999)
        val result = AutomationImportService.import("unknown.flo", bytes)
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        assertTrue((result as AutomationImportResult.AutomateFloRecognized).message.contains("not yet decoded"))
    }

    private fun sampleFlowBeginningToAppKill(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 4) // zigzag(2), next statement ID
            writeUnsigned(out, 2) // two top-level object references
            writeUnsigned(out, 2144) // zigzag(1072), FlowBeginning
            writeUnsigned(out, 2) // statement ID 1
            writeUnsigned(out, 0) // cell X
            writeUnsigned(out, 0) // cell Y
            writeUnsigned(out, 2442) // zigzag(1221), AppKill
            writeUnsigned(out, 4) // statement ID 2
            writeUnsigned(out, 0) // cell X
            writeUnsigned(out, 12) // cell Y = 6
            writeUnsigned(out, 0) // onComplete = null
            writeUnsigned(out, 212) // zigzag(106), StringExpr
            val packageBytes = "com.example.targetapp".toByteArray(Charsets.UTF_8)
            writeUnsigned(out, packageBytes.size.toLong())
            out.write(packageBytes)
            writeUnsigned(out, 0) // empty title
            out.writeByte(0) // hidden
            out.writeByte(0) // parallel
            writeUnsigned(out, 0) // varPayload
            writeUnsigned(out, 0) // varFiberUri
            writeUnsigned(out, 3) // zigzag(-2), back-reference to seen object index 1 (AppKill)
        }
    }.toByteArray()

    private fun sampleWithUnsupportedBlock(typeId: Int): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeUnsigned(out, 0)
            writeUnsigned(out, 1)
            writeUnsigned(out, typeId.toLong() * 2L)
        }
    }.toByteArray()

    private fun writeUnsigned(out: DataOutputStream, value: Long) {
        var remaining = value
        while (remaining and 0x7F.inv().toLong() != 0L) {
            out.writeByte(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        out.writeByte(remaining.toInt())
    }
}
