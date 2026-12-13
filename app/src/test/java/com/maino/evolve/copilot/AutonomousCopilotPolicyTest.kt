package com.maino.evolve.copilot

import org.junit.Assert.assertEquals
import org.junit.Test

class AutonomousCopilotPolicyTest {
    private val action = CopilotAction(
        id = "scan-local-storage", capability = CopilotCapability.STORAGE_AUDIT,
        title = "Scan storage", rationale = "Find duplicate files",
        requiresPermission = true, requiresConfirmation = true
    )

    @Test fun permissionIsRequiredBeforeApproval() {
        assertEquals(
            CopilotDecision.NeedsPermission(CopilotCapability.STORAGE_AUDIT),
            AutonomousCopilotPolicy.evaluate(action, CopilotAuthorization())
        )
    }

    @Test fun confirmationIsRequiredAfterPermission() {
        val auth = CopilotAuthorization(permissionsGranted = setOf(CopilotCapability.STORAGE_AUDIT))
        assertEquals(CopilotDecision.NeedsApproval(action.id), AutonomousCopilotPolicy.evaluate(action, auth))
    }

    @Test fun disabledCapabilityAlwaysBlocks() {
        val auth = CopilotAuthorization(disabledCapabilities = setOf(CopilotCapability.STORAGE_AUDIT))
        assertEquals(CopilotDecision.Disabled(CopilotCapability.STORAGE_AUDIT), AutonomousCopilotPolicy.evaluate(action, auth))
    }

    @Test fun approvedPermittedActionCanProceed() {
        val auth = CopilotAuthorization(
            permissionsGranted = setOf(CopilotCapability.STORAGE_AUDIT),
            approvedActionIds = setOf(action.id)
        )
        assertEquals(CopilotDecision.Allowed, AutonomousCopilotPolicy.evaluate(action, auth))
    }
}
