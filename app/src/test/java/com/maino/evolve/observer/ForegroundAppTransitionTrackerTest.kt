package com.maino.evolve.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundAppTransitionTrackerTest {
    @Test fun recordsForegroundAndBackgroundTransitions() {
        val tracker = ForegroundAppTransitionTracker("com.maino.evolve")
        assertEquals(listOf(ForegroundAppTransition("APP_FOREGROUND", "com.example.mail")),
            tracker.onForeground("com.example.mail"))
        assertEquals(listOf(ForegroundAppTransition("APP_BACKGROUND", "com.example.mail")),
            tracker.onBackground("com.example.mail"))
        assertNull(tracker.currentForegroundPackage())
    }

    @Test fun ignoresDuplicateResumeAndUnrelatedPause() {
        val tracker = ForegroundAppTransitionTracker("com.maino.evolve")
        tracker.onForeground("com.example.mail")
        assertEquals(emptyList<ForegroundAppTransition>(), tracker.onForeground("com.example.mail"))
        assertEquals(emptyList<ForegroundAppTransition>(), tracker.onBackground("com.example.browser"))
        assertEquals("com.example.mail", tracker.currentForegroundPackage())
    }

    @Test fun appSwitchClosesPreviousPackageBeforeOpeningNext() {
        val tracker = ForegroundAppTransitionTracker("com.maino.evolve")
        tracker.onForeground("com.example.mail")
        assertEquals(listOf(
            ForegroundAppTransition("APP_BACKGROUND", "com.example.mail"),
            ForegroundAppTransition("APP_FOREGROUND", "com.example.browser")
        ), tracker.onForeground("com.example.browser"))
    }

    @Test fun ownAppIsNeverRecordedAndClosesPreviousTask() {
        val tracker = ForegroundAppTransitionTracker("com.maino.evolve")
        tracker.onForeground("com.example.mail")
        assertEquals(listOf(ForegroundAppTransition("APP_BACKGROUND", "com.example.mail")),
            tracker.onForeground("com.maino.evolve"))
        assertNull(tracker.currentForegroundPackage())
    }
}
