package com.maino.evolve.automate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateThisInferenceTest {
    private fun observation(time: Long, id: String, type: String = "CLICK") =
        AutomateThisObservation(time, "com.example.app", type, "android.widget.Button", id)

    @Test fun fingerprintsAreStableForSameObservedSequence() {
        val sequence = listOf(observation(1, "id/search"), observation(2, "id/open"))
        assertEquals(AutomateThisInference.fingerprint(sequence), AutomateThisInference.fingerprint(sequence))
    }

    @Test fun purposeIsPresentedAsHypothesisNotFact() {
        val review = AutomateThisInference.review(listOf(observation(1, "id/wifi_settings")), emptyList())
        assertTrue(review.purposeHypothesis.contains("Likely purpose"))
        assertTrue(review.purposeConfidence < 1.0)
    }

    @Test fun uncertainPurposeIsExplicitWhenNoSemanticIdentifiersExist() {
        val review = AutomateThisInference.review(listOf(observation(1, "")), emptyList())
        assertTrue(review.purposeHypothesis.startsWith("Purpose is uncertain"))
    }

    @Test fun recurrenceNeedsMultipleMatchingDemonstrations() {
        val review = AutomateThisInference.review(listOf(observation(1, "id/save")), listOf(1000L))
        assertTrue(review.recurrenceHypothesis.contains("Not enough repeat observations"))
    }

    @Test fun recurrenceIntervalIsEstimatedFromHistory() {
        val review = AutomateThisInference.review(
            listOf(observation(1, "id/save")),
            listOf(1_000L, 3_601_000L, 7_201_000L)
        )
        assertTrue(review.recurrenceHypothesis.contains("hours"))
        assertTrue(review.recurrenceHypothesis.contains("not a guaranteed schedule"))
    }
}
