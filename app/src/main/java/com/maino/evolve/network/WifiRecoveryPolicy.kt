package com.maino.evolve.network

/**
 * Deterministic policy shared by the Wi-Fi recovery and captive-portal controllers.
 * It deliberately contains no privileged shell commands or platform-global settings.
 */
enum class WifiHealth { DISCONNECTED, CONNECTED_UNVALIDATED, CAPTIVE_PORTAL, ONLINE }
enum class PortalProbeResult { VALIDATED, REDIRECT, HTML_PORTAL, SERVER_ERROR, TIMEOUT, IO_ERROR }

object WifiRecoveryPolicy {
    private val retryDelaysMs = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)

    fun health(hasWifiTransport: Boolean, validated: Boolean, captivePortal: Boolean): WifiHealth =
        when {
            !hasWifiTransport -> WifiHealth.DISCONNECTED
            captivePortal -> WifiHealth.CAPTIVE_PORTAL
            validated -> WifiHealth.ONLINE
            else -> WifiHealth.CONNECTED_UNVALIDATED
        }

    fun retryDelayMs(attempt: Int): Long {
        require(attempt >= 0) { "attempt must not be negative" }
        return retryDelaysMs[attempt.coerceAtMost(retryDelaysMs.lastIndex)]
    }

    fun classifyHttpStatus(statusCode: Int): PortalProbeResult = when {
        statusCode == 204 -> PortalProbeResult.VALIDATED
        statusCode in 300..399 -> PortalProbeResult.REDIRECT
        statusCode == 200 -> PortalProbeResult.HTML_PORTAL
        else -> PortalProbeResult.SERVER_ERROR
    }

    /** A click cooldown prevents accessibility event storms from activating one control repeatedly. */
    fun mayActivateControl(lastActivationMs: Long?, nowMs: Long, cooldownMs: Long = 1_500L): Boolean {
        require(cooldownMs >= 0L) { "cooldownMs must not be negative" }
        if (nowMs < 0L) return false
        return lastActivationMs == null || nowMs - lastActivationMs >= cooldownMs
    }

    /**
     * Portal terms and privacy consent are never accepted automatically. This helper
     * only allows automation to continue after the user has explicitly confirmed consent.
     */
    fun maySubmitPortalForm(userConfirmedTerms: Boolean, credentialsConfigured: Boolean): Boolean =
        userConfirmedTerms && credentialsConfigured
}
