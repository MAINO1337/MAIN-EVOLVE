package com.maino.evolve.observer

/**
 * Tracks validated-internet transitions across default-route handoffs.
 *
 * A lost route may already have a replacement. If the replacement is validated,
 * its capabilities callback must be allowed to announce recovery; if no validated
 * route remains, loss is emitted immediately.
 */
internal class NetworkValidationTransitionTracker(initiallyValidated: Boolean = false) {
    private var validated = initiallyValidated

    @Synchronized
    fun reset(initiallyValidated: Boolean) {
        validated = initiallyValidated
    }

    /** Returns the new state only when it differs from the previously observed state. */
    @Synchronized
    fun onCapabilitiesChanged(nowValidated: Boolean): Boolean? {
        if (validated == nowValidated) return null
        validated = nowValidated
        return nowValidated
    }

    /**
     * Returns false when a previously validated default route loses validation.
     * A newly validated replacement is left for its capabilities callback to report.
     */
    @Synchronized
    fun onDefaultNetworkLost(replacementValidated: Boolean): Boolean? {
        val wasValidated = validated
        if (!replacementValidated) validated = false
        return if (wasValidated && !replacementValidated) false else null
    }
}
