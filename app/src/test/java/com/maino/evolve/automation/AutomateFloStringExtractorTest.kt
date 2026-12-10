package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateFloStringExtractorTest {
    @Test fun extractsPrintableRunsWithoutClaimingTheyAreDecodedFields() {
        val bytes = byteArrayOf(
            0, 0, 0,
            *"Sign in to Wi-Fi".toByteArray(Charsets.US_ASCII),
            0,
            *"Continue".toByteArray(Charsets.US_ASCII),
            0,
            1, 2, 3
        )
        val fragments = AutomateFloStringExtractor.extract(bytes)
        assertEquals(listOf("Sign in to Wi-Fi", "Continue"), fragments)
    }

    @Test fun deduplicatesAndCapsPreviewResults() {
        val bytes = ("same text\u0000" + "same text\u0000" + "another string").toByteArray()
        val fragments = AutomateFloStringExtractor.extract(bytes)
        assertEquals(listOf("same text", "another string"), fragments)
    }

    @Test fun ignoresShortRuns() {
        assertTrue(AutomateFloStringExtractor.extract(byteArrayOf(65, 0, 66, 67)).isEmpty())
    }
}
