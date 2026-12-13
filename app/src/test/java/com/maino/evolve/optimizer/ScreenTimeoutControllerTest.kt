package com.maino.evolve.optimizer

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenTimeoutControllerTest {
    @Test fun usesShorterTimeoutForLowUnpluggedBattery() {
        val snapshot = DeviceHealthSnapshot(15, 100, 1000, false, false)
        assertEquals(30_000, ScreenTimeoutController.optimalTimeout(snapshot))
    }

    @Test fun usesSixtySecondBaselineForNormalBattery() {
        val snapshot = DeviceHealthSnapshot(65, 100, 1000, false, false)
        assertEquals(60_000, ScreenTimeoutController.optimalTimeout(snapshot))
    }

    @Test fun doesNotShortenTimeoutWhileCharging() {
        val snapshot = DeviceHealthSnapshot(15, 100, 1000, false, true)
        assertEquals(60_000, ScreenTimeoutController.optimalTimeout(snapshot))
    }
}
