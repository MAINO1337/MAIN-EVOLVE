package com.maino.evolve.automation

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class AutomateFloGraphDecoderTest {
    private class Writer {
        val out = ByteArrayOutputStream()
        fun byte(value: Int) { out.write(value and 0xff) }
        fun bytes(vararg values: Int) { values.forEach(::byte) }
        fun uvar(value: Long) {
            var v = value
            while (v and -128L != 0L) { byte(((v and 127L) or 128L).toInt()); v = v ushr 7 }
            byte(v.toInt())
        }
        fun svar(value: Long) { uvar((value shl 1) xor (value shr 63)) }
        fun utf(value: String) { val data = value.toByteArray(Charsets.UTF_8); uvar(data.size.toLong()); out.write(data) }
        fun result(): ByteArray = out.toByteArray()
    }

    private fun header(payload: Writer): ByteArray = Writer().apply {
        bytes(0x4c, 0x41, 0x46, 0x6c, 0, 114)
        svar(9)
        uvar(1)
        out.write(payload.result())
    }.result()

    private fun simpleFlow(): ByteArray {
        val p = Writer()
        p.svar(1072) // FlowBeginning
        p.svar(1); p.svar(0); p.svar(0)
        p.svar(1046) // Delay action, nested in FlowBeginning.onComplete
        p.svar(2); p.svar(0); p.svar(6)
        p.svar(0) // Delay.onComplete = null
        p.svar(0) // continuity
        p.svar(0) // wakeup
        p.svar(104) // DoubleExpr
        val raw = java.nio.ByteBuffer.allocate(8).putDouble(2.5).array()
        raw.forEach { p.byte(it.toInt()) }
        p.utf("Portal recovery")
        p.byte(0) // hidden
        p.byte(0) // parallel
        p.svar(0) // varPayload
        p.svar(0) // varFiberUri
        return header(p)
    }

    @Test fun importServicePreservesV114AsOpaqueUntilSchemasAreVerified() {
        val result = AutomationImportService.import("portal.flo", simpleFlow())
        assertTrue(result is AutomationImportResult.AutomateFloRecognized)
        val imported = result as AutomationImportResult.AutomateFloRecognized
        assertNull(imported.decodedFlow)
        assertFalse(imported.inspection.graphDecoded)
        assertEquals(java.util.Base64.getEncoder().encodeToString(simpleFlow()), imported.originalBase64)
    }

    // Synthetic fixture exercises the experimental decoder in isolation; it is not an authentic Automate compatibility proof.
    @Test fun experimentalDecoderParsesSyntheticFlowBeginningAndDelayChain() {
        val flow = AutomateFloGraphDecoder.decode(simpleFlow())
        assertEquals("Portal recovery", flow.name)
        assertEquals("LLAMALAB_FLO_DECODED_V114", flow.sourceFormat)
        assertEquals(2, flow.nodes.size)
        assertEquals(AutomationBlockType.TRIGGER, flow.nodes[0].type)
        assertEquals(AutomationBlockType.WAIT, flow.nodes[1].type)
        assertEquals("2.5", flow.nodes[1].config["durationSeconds"])
        assertEquals(AutomationConnection(flow.nodes[0].id, "NEXT", flow.nodes[1].id), flow.connections.single())
    }

    @Test fun refusesUnverifiedVersion115BlockSchemas() {
        val bytes = simpleFlow().also { it[5] = 115 }
        val error = runCatching { AutomateFloGraphDecoder.decode(bytes) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun refusesUnknownObjectTypeInsteadOfGuessingPayloadLength() {
        val p = Writer()
        p.svar(9999)
        val error = runCatching { AutomateFloGraphDecoder.decode(header(p)) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Unsupported Automate"))
    }

    @Test fun rejectsTrailingBytesAfterDecodedGraph() {
        val bytes = simpleFlow() + byteArrayOf(0x01)
        val error = runCatching { AutomateFloGraphDecoder.decode(bytes) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
