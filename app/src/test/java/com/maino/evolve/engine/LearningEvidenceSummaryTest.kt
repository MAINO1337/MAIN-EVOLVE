package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningEvidenceSummaryTest {
    private fun event(id: String, type: String, timestamp: Long, attributes: String = "") =
        DeviceEvent(id, type, "test", timestamp, type, attributes)

    private val emptyReport = AutomateThisLearningReport(0, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    @Test fun summarizesOnlyValidSignalsAndPackageMetadata() {
        val events = listOf(
            event("1", "APP_FOREGROUND", 100L, "package=com.example.mail"),
            event("2", "APP_FOREGROUND", 200L, "package=com.example.mail"),
            event("3", "APP_FOREGROUND", 300L, "package=com.example.calendar"),
            event("4", "SCREEN_ON", 400L),
            event("5", "APP_FOREGROUND", 0L, "package=com.invalid.old"),
            event("6", "APP_FOREGROUND", 500L, "package=bad package")
        )
        val summary = LearningEvidenceSummary.build(events, emptyReport)
        assertEquals(5, summary.totalSignals)
        assertEquals(4, summary.appForegroundSignals)
        assertEquals(2, summary.distinctObservedPackages)
        assertEquals(80, summary.appContextCoveragePercent)
        assertEquals("com.example.mail", summary.topObservedPackages.first().packageName)
        assertEquals(2, summary.topObservedPackages.first().observations)
        assertEquals(100L, summary.earliestTimestamp)
        assertEquals(500L, summary.latestTimestamp)
    }

    @Test fun emptyHistoryHasNoTimestampAndZeroCoverage() {
        val summary = LearningEvidenceSummary.build(emptyList(), emptyReport)
        assertEquals(0, summary.totalSignals)
        assertEquals(0, summary.appContextCoveragePercent)
        assertNull(summary.earliestTimestamp)
        assertNull(summary.latestTimestamp)
        assertTrue(summary.topObservedPackages.isEmpty())
    }

    @Test fun packageListIsBoundedToFiveDeterministicEntries() {
        val events = (1..7).map { index ->
            event(index.toString(), "APP_FOREGROUND", index.toLong(), "package=com.example.app$index")
        }
        val summary = LearningEvidenceSummary.build(events, emptyReport)
        assertEquals(5, summary.topObservedPackages.size)
        assertEquals("com.example.app1", summary.topObservedPackages.first().packageName)
    }
}
