package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class HabitDiscoveryEngineTest {
    private fun event(id: String, time: Long, type: String = "NETWORK_AVAILABLE", source: String = "network") =
        DeviceEvent(id, type, source, time, "sanitized signal")

    @Test fun discoversRepeatedSignalsAndReportsMedianInterval() {
        val base = 1_700_000_000_000L
        val findings = HabitDiscoveryEngine().discover(listOf(
            event("a", base),
            event("b", base + 60 * 60_000L),
            event("c", base + 2 * 60 * 60_000L)
        ))
        assertEquals(1, findings.size)
        assertEquals(3, findings.single().sampleCount)
        assertEquals(60 * 60_000L, findings.single().medianIntervalMillis)
        assertTrue(findings.single().confidence in 0.0..0.85)
        assertTrue(findings.single().purposeHypothesis.startsWith("Possible network"))
    }

    @Test fun doesNotTreatIrregularOneOffEventsAsHabits() {
        val base = 1_700_000_000_000L
        val findings = HabitDiscoveryEngine().discover(listOf(
            event("a", base),
            event("b", base + 60_000L),
            event("c", base + 120_000L)
        ))
        assertTrue(findings.isEmpty())
    }

    @Test fun keepsDifferentSourcesAsSeparateSignals() {
        val base = 1_700_000_000_000L
        val findings = HabitDiscoveryEngine().discover(listOf(
            event("a", base, source = "wifi"),
            event("b", base + 3_600_000L, source = "mobile"),
            event("c", base + 7_200_000L, source = "wifi"),
            event("d", base + 10_800_000L, source = "mobile")
        ))
        assertTrue(findings.isEmpty())
    }

    @Test fun ignoresDuplicateIdsAndInvalidTimestamps() {
        val base = 1_700_000_000_000L
        val findings = HabitDiscoveryEngine().discover(listOf(
            event("same", base),
            event("same", base + 3_600_000L),
            event("b", base + 7_200_000L),
            event("bad", 0L)
        ))
        assertTrue(findings.isEmpty())
    }


    @Test fun separatesAccessibilityEventsByAppAndControlContext() {
        val base = 1_700_000_000_000L
        fun ui(id: String, time: Long, pkg: String, view: String) =
            DeviceEvent(id, "UI_CONTROL_CLICKED", "AccessibilityStructure", time,
                "Structural UI event", "package=$pkg;class=android.widget.Button;viewId=$view")
        val findings = HabitDiscoveryEngine().discover(listOf(
            ui("a", base, "com.example.one", "one:id/continue"),
            ui("b", base + 3_600_000L, "com.example.two", "two:id/continue"),
            ui("c", base + 7_200_000L, "com.example.one", "one:id/continue"),
            ui("d", base + 10_800_000L, "com.example.two", "two:id/continue"),
            ui("e", base + 14_400_000L, "com.example.one", "one:id/continue")
        ))
        assertEquals(1, findings.size)
        assertTrue(findings.single().contextDescription.contains("one"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun requiresAtLeastThreeSamples() {
        HabitDiscoveryEngine().discover(emptyList(), minimumSamples = 2)
    }
}
