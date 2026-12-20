package com.maino.evolve.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkValidationTransitionTrackerTest {
    @Test fun emitsOnlyActualValidationStateChanges() {
        val tracker = NetworkValidationTransitionTracker()
        assertEquals(true, tracker.onCapabilitiesChanged(true))
        assertNull(tracker.onCapabilitiesChanged(true))
        assertEquals(false, tracker.onCapabilitiesChanged(false))
        assertNull(tracker.onCapabilitiesChanged(false))
    }

    @Test fun validatedRouteLossEmitsUnvalidatedAndAllowsLaterRecovery() {
        val tracker = NetworkValidationTransitionTracker(initiallyValidated = true)
        assertEquals(false, tracker.onDefaultNetworkLost(replacementValidated = false))
        assertNull(tracker.onCapabilitiesChanged(false))
        assertEquals(true, tracker.onCapabilitiesChanged(true))
    }

    @Test fun validatedToValidatedRouteHandoffDoesNotInventAnOutage() {
        val tracker = NetworkValidationTransitionTracker(initiallyValidated = true)
        assertNull(tracker.onDefaultNetworkLost(replacementValidated = true))
        assertNull(tracker.onCapabilitiesChanged(true))
    }

    @Test fun unvalidatedToValidatedRouteHandoffStillEmitsRecovery() {
        val tracker = NetworkValidationTransitionTracker(initiallyValidated = false)
        assertNull(tracker.onDefaultNetworkLost(replacementValidated = true))
        assertEquals(true, tracker.onCapabilitiesChanged(true))
    }

    @Test fun resetEstablishesCurrentNetworkBaselineWithoutSyntheticEvent() {
        val tracker = NetworkValidationTransitionTracker()
        tracker.reset(initiallyValidated = true)
        assertNull(tracker.onCapabilitiesChanged(true))
    }
}
