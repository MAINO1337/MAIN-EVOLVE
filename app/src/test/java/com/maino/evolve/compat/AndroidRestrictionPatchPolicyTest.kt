package com.maino.evolve.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidRestrictionPatchPolicyTest {
    @Test
    fun fullCapabilityModeRequiresAuthorisedShizuku() {
        assertFalse(AndroidRestrictionPatchPolicy.mayExposeFullCapabilityMode(false))
        assertTrue(AndroidRestrictionPatchPolicy.mayExposeFullCapabilityMode(true))
    }

    @Test
    fun runtimePatchSessionTracksPrivilegeAvailability() {
        assertEquals(
            RuntimePatchSessionState.WAITING_FOR_SHIZUKU,
            AndroidRestrictionPatchPolicy.sessionState(false)
        )
        assertEquals(
            RuntimePatchSessionState.ACTIVE,
            AndroidRestrictionPatchPolicy.sessionState(true)
        )
    }

    @Test
    fun userActionFallbackOnlyFollowsUnverifiedDirectOperation() {
        assertFalse(AndroidRestrictionPatchPolicy.shouldOfferUserActionFallback(true))
        assertTrue(AndroidRestrictionPatchPolicy.shouldOfferUserActionFallback(false))
    }
}
