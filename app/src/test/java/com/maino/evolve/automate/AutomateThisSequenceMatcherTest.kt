package com.maino.evolve.automate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateThisSequenceMatcherTest {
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
}
