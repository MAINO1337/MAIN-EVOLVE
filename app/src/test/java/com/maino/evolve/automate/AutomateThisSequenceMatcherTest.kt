package com.maino.evolve.automate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateThisSequenceMatcherTest {
    private fun event(time: Long, key: String): AutomateThisObservation {
        val parts = key.split("|", limit = 3)
        return AutomateThisObservation(time, parts[0], parts[1], parts[2], "")
    }

    @Test fun detectsExactTrailingSequence() {
        val template = listOf("app|CLICK|buttonA", "app|SCREEN|screenB")
        val observed = listOf("other|CLICK|x", "app|CLICK|buttonA", "app|SCREEN|screenB")
        assertTrue(AutomateThisSequenceMatcher.matchesTrailingSequence(observed, template))
    }
    @Test fun rejectsPartialSequence() {
        val template = listOf("app|CLICK|buttonA", "app|SCREEN|screenB")
        assertFalse(AutomateThisSequenceMatcher.matchesTrailingSequence(listOf("app|CLICK|buttonA"), template))
    }
    @Test fun rejectsWrongOrder() {
        val template = listOf("app|CLICK|buttonA", "app|SCREEN|screenB")
        assertFalse(AutomateThisSequenceMatcher.matchesTrailingSequence(listOf("app|SCREEN|screenB", "app|CLICK|buttonA"), template))
    }
    @Test fun rejectsEmptyTemplate() {
        assertFalse(AutomateThisSequenceMatcher.matchesTrailingSequence(listOf("event"), emptyList()))
    }
    @Test fun toleratesLimitedUnrelatedEventsBetweenDemonstratedSteps() {
        val template = listOf("mail|CLICK|compose", "mail|CLICK|send")
        val observed = listOf(event(1_000, "mail|CLICK|compose"), event(1_400, "android|SCREEN|dialog"), event(2_000, "mail|CLICK|send"))
        assertTrue(AutomateThisSequenceMatcher.matchesRecentSequence(observed, template))
    }
    @Test fun doesNotMatchIfNewestEventIsNotTheFinalStep() {
        val template = listOf("mail|CLICK|compose", "mail|CLICK|send")
        val observed = listOf(event(1_000, "mail|CLICK|compose"), event(2_000, "mail|CLICK|send"), event(2_500, "mail|SCREEN|inbox"))
        assertFalse(AutomateThisSequenceMatcher.matchesRecentSequence(observed, template))
    }
    @Test fun rejectsTooManyUnrelatedEvents() {
        val template = listOf("mail|CLICK|compose", "mail|CLICK|send")
        val observed = listOf(event(1_000, "mail|CLICK|compose"), event(1_100, "android|SCREEN|a"), event(1_200, "android|SCREEN|b"), event(1_300, "android|SCREEN|c"), event(2_000, "mail|CLICK|send"))
        assertFalse(AutomateThisSequenceMatcher.matchesRecentSequence(observed, template))
    }
    @Test fun rejectsEventsOutsideTimeWindow() {
        val template = listOf("mail|CLICK|compose", "mail|CLICK|send")
        val observed = listOf(event(1_000, "mail|CLICK|compose"), event(40_000, "mail|CLICK|send"))
        assertFalse(AutomateThisSequenceMatcher.matchesRecentSequence(observed, template))
    }
    @Test fun matchesSingleEventTemplate() {
        val template = listOf("mail|CLICK|send")
        assertTrue(AutomateThisSequenceMatcher.matchesRecentSequence(listOf(event(2_000, "mail|CLICK|send")), template))
    }
}
