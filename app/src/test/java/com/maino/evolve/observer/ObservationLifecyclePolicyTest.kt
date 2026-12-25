package com.maino.evolve.observer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationLifecyclePolicyTest {
    @Test fun explicitStartRequiresPersistedConsent() {
        assertTrue(ObservationLifecyclePolicy.shouldStart(true, DeviceObservationService.ACTION_START))
        assertFalse(ObservationLifecyclePolicy.shouldStart(false, DeviceObservationService.ACTION_START))
    }

    @Test fun stickyRestartRequiresPersistedConsent() {
        assertTrue(ObservationLifecyclePolicy.shouldStart(true, null))
        assertFalse(ObservationLifecyclePolicy.shouldStart(false, null))
    }

    @Test fun unknownActionsNeverStartObservation() {
        assertFalse(ObservationLifecyclePolicy.shouldStart(true, "unexpected.action"))
        assertFalse(ObservationLifecyclePolicy.shouldStart(false, "unexpected.action"))
    }
}
