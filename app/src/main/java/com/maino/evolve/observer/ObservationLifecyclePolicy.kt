package com.maino.evolve.observer

/**
 * Keeps Android START_STICKY process recreation behind the user's persisted opt-in.
 * A null action is the platform's sticky restart; it is not fresh consent.
 */
internal object ObservationLifecyclePolicy {
    fun shouldStart(savedConsent: Boolean, action: String?): Boolean {
        if (!savedConsent) return false
        return action == null || action == DeviceObservationService.ACTION_START
    }
}
