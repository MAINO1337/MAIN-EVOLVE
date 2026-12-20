package com.maino.evolve.observer

import kotlin.math.sqrt

/**
 * Pure, low-power pickup heuristic adapted from Cue's MIT-licensed MotionProvider.
 * A pickup is emitted only after a near-proximity sample followed by sufficient
 * accelerometer change within a short time window.
 */
class MotionPickupDetector(
    private val jerkThreshold: Double = DEFAULT_JERK_THRESHOLD,
    private val proximityWindowMs: Long = DEFAULT_PROXIMITY_WINDOW_MS
) {
    private var lastNearAt = 0L
    private var lastAcceleration: FloatArray? = null
    private var lastAccelerationAt = 0L

    @Synchronized
    fun onProximity(distance: Float, maximumRange: Float, elapsedRealtimeMs: Long) {
        if (!distance.isFinite() || !maximumRange.isFinite() || maximumRange <= 0f) return
        if (distance < maximumRange && elapsedRealtimeMs > 0L) lastNearAt = elapsedRealtimeMs
    }

    @Synchronized
    fun onAcceleration(x: Float, y: Float, z: Float, elapsedRealtimeMs: Long): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || elapsedRealtimeMs <= 0L) return false
        val previous = lastAcceleration
        val previousAt = lastAccelerationAt
        lastAcceleration = floatArrayOf(x, y, z)
        lastAccelerationAt = elapsedRealtimeMs
        if (previous == null || elapsedRealtimeMs <= previousAt) return false

        val delta = sqrt(
            ((x - previous[0]) * (x - previous[0]) +
                (y - previous[1]) * (y - previous[1]) +
                (z - previous[2]) * (z - previous[2])).toDouble()
        )
        val jerk = delta / (elapsedRealtimeMs - previousAt).coerceAtLeast(1L) * 1_000.0
        val nearRecently = lastNearAt > 0L &&
            elapsedRealtimeMs >= lastNearAt &&
            elapsedRealtimeMs - lastNearAt <= proximityWindowMs
        if (nearRecently && jerk > jerkThreshold) {
            lastNearAt = 0L
            return true
        }
        if (lastNearAt > 0L && elapsedRealtimeMs - lastNearAt > proximityWindowMs) lastNearAt = 0L
        return false
    }

    @Synchronized
    fun reset() {
        lastNearAt = 0L
        lastAcceleration = null
        lastAccelerationAt = 0L
    }

    companion object {
        const val DEFAULT_JERK_THRESHOLD = 28.0
        const val DEFAULT_PROXIMITY_WINDOW_MS = 2_000L
    }
}
