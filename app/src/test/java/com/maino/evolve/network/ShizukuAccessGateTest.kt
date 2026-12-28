package com.maino.evolve.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuAccessGateTest {
    @Test fun liveBinderWithoutPermissionNeverEnablesPrivilegedTier() {
        val access = ShizukuAccessSnapshot(binderAlive = true, permissionGranted = false)

        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(access))
        assertEquals(
            WifiRecoveryTier.ACCESSIBILITY,
            ShizukuAccessGate.recoveryTier(access, accessibilityEnabled = true)
        )
        assertEquals(
            WifiRecoveryTier.SETTINGS_PANEL,
            ShizukuAccessGate.recoveryTier(access, accessibilityEnabled = false)
        )
    }

    @Test fun permissionRevocationImmediatelyFallsBackDespiteLiveBinder() {
        val previouslyAuthorized = ShizukuAccessSnapshot(binderAlive = true, permissionGranted = true)
        val afterRevocation = previouslyAuthorized.copy(permissionGranted = false)

        assertTrue(ShizukuAccessGate.mayExecutePrivilegedOperation(previouslyAuthorized))
        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(afterRevocation))
        assertEquals(
            WifiRecoveryTier.ACCESSIBILITY,
            ShizukuAccessGate.recoveryTier(afterRevocation, accessibilityEnabled = true)
        )
    }

    @Test fun binderDeathInvalidatesPermissionAndFallsBack() {
        val afterBinderDeath = ShizukuAccessSnapshot(binderAlive = false, permissionGranted = true)

        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(afterBinderDeath))
        assertEquals(
            WifiRecoveryTier.SETTINGS_PANEL,
            ShizukuAccessGate.recoveryTier(afterBinderDeath, accessibilityEnabled = false)
        )
    }

    @Test fun permissionWithoutLiveBinderIsNotAuthorization() {
        val inconsistent = ShizukuAccessSnapshot(binderAlive = false, permissionGranted = true)
        assertFalse(ShizukuAccessGate.mayExecutePrivilegedOperation(inconsistent))
    }
}
