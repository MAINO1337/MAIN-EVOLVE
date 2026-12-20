package com.maino.evolve.observer

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Proximity-gated pickup detector adapted from Cue's MIT-licensed motion
 * detection approach, reimplemented for EVOLVE's bounded event lifecycle.
 * See third_party/NOTICE and third_party/Cue-LICENSE for attribution.
 */
class MotionPickupDetector(
    private val jerkThreshold: Double = DEFAULT_JERK_THRESHOLD,
    private val proximityWindowMs: Long = DEFAULT_PROXIMITY_WINDOW_MS
) {
    private var lastNearAt = 0L
    private var lastMagnitude: Double? = null
    private var lastAccelerationAt = 0L

    init {
        require(jerkThreshold > 0.0 && jerkThreshold.isFinite())
        require(proximityWindowMs in 100L..10_000L)
    }

    @Synchronized
    fun onProximity(distance: Float, maximumRange: Float, elapsedRealtimeMs: Long) {
        if (!distance.isFinite() || !maximumRange.isFinite() || maximumRange <= 0f) return
        if (distance < maximumRange && elapsedRealtimeMs > 0L) lastNearAt = elapsedRealtimeMs
    }

    @Synchronized
    fun onAcceleration(x: Float, y: Float, z: Float, elapsedRealtimeMs: Long): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || elapsedRealtimeMs <= 0L) return false

        val magnitude = sqrt(x.toDouble() * x + y.toDouble() * y + z.toDouble() * z)
        val previousMagnitude = lastMagnitude
        val previousAt = lastAccelerationAt
        lastMagnitude = magnitude
        lastAccelerationAt = elapsedRealtimeMs
        if (previousMagnitude == null || elapsedRealtimeMs <= previousAt) return false

        val elapsedMs = elapsedRealtimeMs - previousAt
        if (elapsedMs > MAX_SAMPLE_GAP_MS) {
            expireProximity(elapsedRealtimeMs)
            return false
        }

        val accelerationImpulsePerSecond = abs(magnitude - previousMagnitude) * 1_000.0 / elapsedMs
        val nearRecently = lastNearAt > 0L &&
            elapsedRealtimeMs >= lastNearAt &&
            elapsedRealtimeMs - lastNearAt <= proximityWindowMs
        if (nearRecently && accelerationImpulsePerSecond > jerkThreshold) {
            lastNearAt = 0L
            return true
        }
        expireProximity(elapsedRealtimeMs)
        return false
    }

    @Synchronized
    fun reset() {
        lastNearAt = 0L
        lastMagnitude = null
        lastAccelerationAt = 0L
    }

    private fun expireProximity(nowMs: Long) {
        if (lastNearAt > 0L && nowMs >= lastNearAt && nowMs - lastNearAt > proximityWindowMs) {
            lastNearAt = 0L
        }
    }

    companion object {
        const val DEFAULT_JERK_THRESHOLD = 28.0
        const val DEFAULT_PROXIMITY_WINDOW_MS = 2_000L
        private const val MAX_SAMPLE_GAP_MS = 1_000L
    }
}
