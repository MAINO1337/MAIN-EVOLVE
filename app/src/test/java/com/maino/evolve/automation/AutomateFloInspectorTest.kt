package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class AutomateFloInspectorTest {
    private fun minimalFlo(version: Int = 115): ByteArray = ByteArrayOutputStream().also { buffer ->
        DataOutputStream(buffer).use { out ->
            out.writeInt(0x4C41466C)
            out.writeShort(version)
            out.writeByte(10) // zig-zag encoded next statement id = 5
            out.writeByte(1)  // one top-level object
            out.writeBytes("Flow title")
            out.writeByte(0)
        }
    }.toByteArray()

    @Test fun reportsHeaderSizeDigestAndReadableFragments() {
        val bytes = minimalFlo()
        val result = AutomateFloInspector.inspect(bytes)

        assertEquals(115, result.header.version)
        assertEquals(5L, result.header.nextStatementId)
        assertEquals(1, result.header.topLevelObjectCount)
        assertEquals(bytes.size, result.byteSize)
        assertTrue(result.sha256.matches(Regex("[0-9a-f]{64}")))
        assertTrue(result.printableTextFragmentCount >= 1)
        assertEquals(bytes.size - result.header.payloadOffset, result.payloadByteCount)
        assertFalse(result.graphDecoded)
        assertTrue(result.graphCompatibilitySummary.contains("block schemas are not verified"))
    }

    @Test fun v114ReportDoesNotClaimBlockSchemaCompatibility() {
        val result = AutomateFloInspector.inspect(minimalFlo(114))
        assertTrue(result.graphCompatibilitySummary.contains("Graph not decoded"))
        assertTrue(result.graphCompatibilitySummary.contains("original bytes preserved"))
    }

    @Test fun unknownVersionReportExplainsSafeFallback() {
        val result = AutomateFloInspector.inspect(minimalFlo(116))
        assertTrue(result.graphCompatibilitySummary.contains("Unknown format version"))
        assertTrue(result.graphCompatibilitySummary.contains("decoding disabled"))
    }

    @Test fun rejectsOversizedFilesBeforeScanning() {
        val error = runCatching {
            AutomateFloInspector.inspect(ByteArray(5 * 1024 * 1024 + 1))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
