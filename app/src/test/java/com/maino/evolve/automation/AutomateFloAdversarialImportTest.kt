package com.maino.evolve.automation

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adversarial boundary coverage for untrusted .flo files.
 *
 * These tests exercise the public import boundary rather than only parser
 * internals: malformed input must become a controlled Unsupported result and
 * any recognized-but-partial import must retain the exact original bytes.
 */
class AutomateFloAdversarialImportTest {
    private fun writeUnsigned(out: ByteArrayOutputStream, value: Long) {
        var remaining = value
        while ((remaining and -128L) != 0L) {
            out.write(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        out.write((remaining and 0x7F).toInt())
    }

    private fun writeSigned(out: ByteArrayOutputStream, value: Long) {
        writeUnsigned(out, (value shl 1) xor (value shr 63))
    }

    private fun writeUtf(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeUnsigned(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun validFlow(): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeInt(0x4C41466C)
            it.writeShort(114)
        }
        writeSigned(out, 2L)
        writeUnsigned(out, 1L)

        // Flow beginning, with a null next edge and a complete payload.
        writeSigned(out, 1072L)
        writeSigned(out, 1L)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        writeUtf(out, "Adversarial fixture")
        out.write(0)
        out.write(0)
        writeSigned(out, 0L)
        writeSigned(out, 0L)
        return out.toByteArray()
    }

    @Test
    fun everyTruncatedPrefixIsRejectedOrPreservedWithoutEscapingImportBoundary() {
        val complete = validFlow()

        for (length in 0 until complete.size) {
            val prefix = complete.copyOf(length)
            val result = AutomationImportService.import("truncated.flo", prefix)

            assertFalse(
                "A truncated .flo must never be misclassified as native JSON at byte length $length.",
                result is AutomationImportResult.NativeFlow
            )
            if (result is AutomationImportResult.AutomateFloRecognized) {
                assertEquals(
                    "Recognized partial imports must preserve every original byte at length $length.",
                    prefix.toList(),
                    Base64.getDecoder().decode(result.originalBase64).toList()
                )
            } else {
                assertTrue(
                    "Malformed prefixes must return a controlled Unsupported result at length $length.",
                    result is AutomationImportResult.Unsupported
                )
            }
        }
    }

    @Test
    fun singleByteMutationsNeverEscapeTheImportBoundaryOrBecomeNativeFlows() {
        val original = validFlow()

        for (index in original.indices) {
            val mutated = original.copyOf()
            mutated[index] = (mutated[index].toInt() xor 0x01).toByte()

            val result = try {
                AutomationImportService.import("mutated.flo", mutated)
            } catch (failure: Throwable) {
                throw AssertionError("Mutation at byte $index escaped the import boundary.", failure)
            }

            assertFalse(
                "Binary .flo mutation at byte $index must not be treated as native JSON.",
                result is AutomationImportResult.NativeFlow
            )
            if (result is AutomationImportResult.AutomateFloRecognized) {
                assertEquals(
                    "The original mutated payload must remain byte-exact at index $index.",
                    mutated.toList(),
                    Base64.getDecoder().decode(result.originalBase64).toList()
                )
            }
        }
    }

    @Test
    fun rejectsFilesAboveTheFiveMegabyteParserLimit() {
        val oversized = ByteArray(5 * 1024 * 1024 + 1)

        val directFailure = runCatching {
            AutomateFloBinaryReader.read(oversized)
        }.exceptionOrNull()
        assertTrue("The binary reader must enforce its hard input-size limit.", directFailure is IllegalArgumentException)

        val imported = AutomationImportService.import("oversized.flo", oversized)
        assertTrue(imported is AutomationImportResult.Unsupported)
    }

    @Test
    fun nonFloFilenameDoesNotEnterBinaryParser() {
        val result = AutomationImportService.import("fixture.bin", byteArrayOf(1, 2, 3))
        assertTrue(result is AutomationImportResult.Unsupported)
    }
}
