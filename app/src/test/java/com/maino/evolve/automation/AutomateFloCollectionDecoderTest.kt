package com.maino.evolve.automation

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateFloCollectionDecoderTest {
    @Test fun decodesArrayAddWithTypedIndexVariableAndValueExpressions() {
        val flow = AutomateFloDecoder.decode(arrayAddSample(), "Array import")
        val node = flow.nodes.single { it.type == AutomationBlockType.ARRAY_ADD }
        assertEquals("items", node.config["arrayName"])
        assertEquals("1.0", node.config["index"])
        assertEquals("3", node.config["value"])
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    private fun arrayAddSample(): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(114)
            writeVarint(out, 4) // zigzag next statement ID 2
            writeVarint(out, 1) // one top-level FlowBeginning object
            writeVarint(out, 2144) // FlowBeginning 1072
            writeVarint(out, 2) // statement ID 1
            writeVarint(out, 0)
            writeVarint(out, 0)
            writeVarint(out, 2018) // ArrayAdd 1009
            writeVarint(out, 4) // statement ID 2
            writeVarint(out, 0)
            writeVarint(out, 12)
            writeVarint(out, 0) // onComplete
            writeVarint(out, 208) // DoubleExpr 104
            out.writeDouble(1.0)
            writeVarint(out, 204) // VariableExpr 102
            writeUtf(out, "items")
            writeVarint(out, 212) // StringExpr 106
            writeUtf(out, "3")
            writeVarint(out, 0) // FlowBeginning title
            out.writeByte(0) // hidden
            out.writeByte(0) // parallel
            writeVarint(out, 0) // var payload
            writeVarint(out, 0) // fiber URI
        }
    }.toByteArray()

    private fun writeUtf(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun writeVarint(out: DataOutputStream, value: Long) {
        var remaining = value
        while (remaining and 0x7F.inv().toLong() != 0L) {
            out.writeByte(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        out.writeByte(remaining.toInt())
    }
}
