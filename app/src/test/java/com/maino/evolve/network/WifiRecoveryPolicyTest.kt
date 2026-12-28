package com.maino.evolve.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiRecoveryPolicyTest {
    @Test fun retryBackoffIsFastInitiallyAndCapsAtFifteenSeconds() {
        assertEquals(1_000L, WifiRecoveryPolicy.retryDelayMs(0))
        assertEquals(2_000L, WifiRecoveryPolicy.retryDelayMs(1))
        assertEquals(4_000L, WifiRecoveryPolicy.retryDelayMs(2))
        assertEquals(8_000L, WifiRecoveryPolicy.retryDelayMs(3))
        assertEquals(15_000L, WifiRecoveryPolicy.retryDelayMs(4))
        assertEquals(15_000L, WifiRecoveryPolicy.retryDelayMs(50))
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeRetryAttemptIsRejected() {
        WifiRecoveryPolicy.retryDelayMs(-1)
    }

    @Test fun networkHealthPrioritizesCaptivePortalThenValidation() {
        assertEquals(WifiHealth.DISCONNECTED, WifiRecoveryPolicy.health(false, true, true))
        assertEquals(WifiHealth.CAPTIVE_PORTAL, WifiRecoveryPolicy.health(true, false, true))
        assertEquals(WifiHealth.ONLINE, WifiRecoveryPolicy.health(true, true, false))
        assertEquals(WifiHealth.CONNECTED_UNVALIDATED, WifiRecoveryPolicy.health(true, false, false))
    }

    @Test fun onlyHttp204CountsAsValidatedConnectivity() {
        assertEquals(PortalProbeResult.VALIDATED, WifiRecoveryPolicy.classifyHttpStatus(204))
        assertEquals(PortalProbeResult.REDIRECT, WifiRecoveryPolicy.classifyHttpStatus(302))
        assertEquals(PortalProbeResult.REDIRECT, WifiRecoveryPolicy.classifyHttpStatus(307))
        assertEquals(PortalProbeResult.HTML_PORTAL, WifiRecoveryPolicy.classifyHttpStatus(200))
        assertEquals(PortalProbeResult.SERVER_ERROR, WifiRecoveryPolicy.classifyHttpStatus(503))
    }

    @Test fun accessibilityActivationHasDuplicateClickCooldown() {
        assertTrue(WifiRecoveryPolicy.mayActivateControl(null, 1_000))
        assertFalse(WifiRecoveryPolicy.mayActivateControl(1_000, 2_499))
        assertTrue(WifiRecoveryPolicy.mayActivateControl(1_000, 2_500))
        assertFalse(WifiRecoveryPolicy.mayActivateControl(3_000, 2_000))
    }

    @Test fun portalSubmissionRequiresExplicitTermsConsentAndConfiguredCredentials() {
        assertFalse(WifiRecoveryPolicy.maySubmitPortalForm(false, true))
        assertFalse(WifiRecoveryPolicy.maySubmitPortalForm(true, false))
        assertTrue(WifiRecoveryPolicy.maySubmitPortalForm(true, true))
    }
}
