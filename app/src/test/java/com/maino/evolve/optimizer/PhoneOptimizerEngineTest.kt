package com.maino.evolve.optimizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneOptimizerEngineTest {
    @Test fun lowStorageAndLowBatteryArePrioritized() {
        val prefs = OptimizationId.entries.map { OptimizationPreference(it) }
        val result = PhoneOptimizerEngine().analyse(
            DeviceHealthSnapshot(10, 5, 100, false, false), prefs
        )
        assertEquals(
            listOf(OptimizationId.STORAGE_PRESSURE_REVIEW, OptimizationId.BATTERY_USAGE_REVIEW),
            result.take(2).map { it.id }
        )
    }

    @Test fun screenTimeoutRecommendationRespectsCurrentSetting() {
        val snapshot = DeviceHealthSnapshot(70, 500, 1000, false, false, 120_000)
        val result = PhoneOptimizerEngine().analyse(
            snapshot, listOf(OptimizationPreference(OptimizationId.SCREEN_TIMEOUT))
        )
        assertEquals(OptimizationId.SCREEN_TIMEOUT, result.single().id)
    }

    @Test fun disabledOptimizationIsNotRecommended() {
        val result = PhoneOptimizerEngine().analyse(
            DeviceHealthSnapshot(10, 5, 100, false, false),
            listOf(OptimizationPreference(OptimizationId.BATTERY_USAGE_REVIEW, enabled = false))
        )
        assertTrue(result.isEmpty())
    }
}
