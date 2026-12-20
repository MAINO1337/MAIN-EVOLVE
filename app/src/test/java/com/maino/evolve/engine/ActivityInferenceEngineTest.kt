package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityInferenceEngineTest {
    private val inference = ActivityInferenceEngine()

    private fun session(vararg types: String): TaskSession {
        val events = types.mapIndexed { index, type ->
            DeviceEvent(index.toString(), type, "test", 1_000L + index, type)
        }
        return TaskSession(
            startTimestamp = 1_000L,
            endTimestamp = 1_000L + types.size - 1,
            events = events,
            eventTypes = types.distinct(),
            contextFingerprint = ""
        )
    }

    @Test fun identifiesScreenActivityOnlyWhenBothTransitionsExist() {
        val result = inference.infer(listOf(session("SCREEN_ON", "SCREEN_OFF")))
        assertEquals(1, result.size)
        assertEquals("SCREEN_INTERACTION", result.single().activityClass)
        assertEquals(0.45, result.single().heuristicEvidenceScore, 0.0001)
    }

    @Test fun identifiesNetworkAndPowerCategoriesIndependently() {
        val result = inference.infer(listOf(session(
            "NETWORK_AVAILABLE", "NETWORK_LOST",
            "POWER_CONNECTED", "POWER_DISCONNECTED"
        )))
        assertEquals(2, result.size)
        assertTrue(result.any { it.activityClass == "NETWORK_TRANSITION" })
        assertTrue(result.any { it.activityClass == "POWER_STATE_TRANSITION" })
    }

    @Test fun doesNotInferFromOneTransitionOrRepeatedSameSignal() {
        assertTrue(inference.infer(listOf(session("SCREEN_ON"))).isEmpty())
        assertTrue(inference.infer(listOf(session("SCREEN_ON", "SCREEN_ON"))).isEmpty())
    }

    @Test fun neverClaimsToKnowUserPurpose() {
        val result = inference.infer(listOf(session("SCREEN_ON", "SCREEN_OFF")))
        assertFalse(result.single().userPurposeKnown)
        assertTrue(result.single().explanation.contains("display"))
    }

    @Test fun identifiesExplicitUiInteractionSequenceWithoutInferringPurpose() {
        val result = inference.infer(listOf(session("UI_NODE_CLICKED", "UI_NODE_SCROLLED"))).single()
        assertEquals("UI_INTERACTION_SEQUENCE", result.activityClass)
        assertEquals(2, result.supportingEventCount)
        assertFalse(result.userPurposeKnown)
        assertTrue(result.explanation.contains("purpose are not inferred"))
    }

    @Test fun heuristicScoreIsBounded() {
        val result = inference.infer(listOf(session(
            "SCREEN_ON", "SCREEN_OFF", "NETWORK_CAPABILITIES",
            "BATTERY_STATE", "POWER_CONNECTED", "POWER_DISCONNECTED",
            "SCREEN_ON", "SCREEN_OFF", "SCREEN_ON"
        )))
        assertTrue(result.all { it.heuristicEvidenceScore in 0.0..ActivityInferenceEngine.MAX_HEURISTIC_SCORE })
    }
    @Test fun infersAppUsageSessionWithoutClaimingPurpose() {
        val session = TaskSession(
            startTimestamp = 1000L,
            endTimestamp = 2000L,
            events = listOf(
                DeviceEvent("1", "APP_FOREGROUND", "UsageStatsManager", 1000L, "opened", "package=com.example.mail"),
                DeviceEvent("2", "APP_BACKGROUND", "UsageStatsManager", 2000L, "closed", "package=com.example.mail")
            ),
            eventTypes = listOf("APP_FOREGROUND", "APP_BACKGROUND"),
            contextFingerprint = "app=com.example.mail"
        )
        val result = ActivityInferenceEngine().infer(listOf(session)).single()
        assertEquals("APP_USAGE_SESSION", result.activityClass)
        assertFalse(result.userPurposeKnown)
        assertTrue(result.explanation.contains("purpose is not inferred"))
    }
}
