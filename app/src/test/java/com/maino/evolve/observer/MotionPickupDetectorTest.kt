package com.maino.evolve.observer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPickupDetectorTest {
    @Test fun requiresNearProximityBeforePickupMotion() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        assertFalse(detector.onAcceleration(0f, 0f, 15f, 1_100L))
    }

    @Test fun detectsPickupAfterNearProximityAndStrongAccelerationChange() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        detector.onProximity(0f, 5f, 1_050L)
        assertTrue(detector.onAcceleration(0f, 0f, 15f, 1_150L))
    }

    @Test fun rejectsPickupAfterProximityWindowExpires() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        detector.onProximity(0f, 5f, 1_050L)
        assertFalse(detector.onAcceleration(0f, 0f, 15f, 4_000L))
    }

    @Test fun farProximityDoesNotArmPickupDetection() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        detector.onProximity(5f, 5f, 1_050L)
        assertFalse(detector.onAcceleration(0f, 0f, 15f, 1_150L))
    }

    @Test fun rejectsInvalidSensorSamplesAndInvalidThresholds() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            MotionPickupDetector(jerkThreshold = Double.NaN)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            MotionPickupDetector(proximityWindowMs = 50L)
        }
        val detector = MotionPickupDetector()
        detector.onProximity(Float.NaN, 5f, 1_050L)
        assertFalse(detector.onAcceleration(Float.POSITIVE_INFINITY, 0f, 9.8f, 1_100L))
        assertFalse(detector.onAcceleration(0f, 0f, 9.8f, 1_000L))
    }

    @Test fun ignoresAccelerationSamplesSeparatedByAnExcessiveGap() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        detector.onProximity(0f, 5f, 1_050L)
        assertFalse(detector.onAcceleration(0f, 0f, 15f, 2_500L))
    }

    @Test fun pickupSignalIsOneShotUntilProximityIsObservedAgain() {
        val detector = MotionPickupDetector()
        detector.onAcceleration(0f, 0f, 9.8f, 1_000L)
        detector.onProximity(0f, 5f, 1_050L)
        assertTrue(detector.onAcceleration(0f, 0f, 15f, 1_150L))
        assertFalse(detector.onAcceleration(0f, 0f, 9.8f, 1_250L))
    }
}
