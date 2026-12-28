package com.maino.evolve.compat

enum class RuntimePatchSessionState { ACTIVE, WAITING_FOR_SHIZUKU }

/** Pure policy for deciding whether EVOLVE may expose its full-capability runtime. */
object AndroidRestrictionPatchPolicy {
    fun sessionState(shizukuReady: Boolean): RuntimePatchSessionState =
        if (shizukuReady) RuntimePatchSessionState.ACTIVE else RuntimePatchSessionState.WAITING_FOR_SHIZUKU

    fun mayExposeFullCapabilityMode(shizukuReady: Boolean): Boolean = shizukuReady

    fun shouldOfferUserActionFallback(directOperationVerified: Boolean): Boolean =
        !directOperationVerified
}
