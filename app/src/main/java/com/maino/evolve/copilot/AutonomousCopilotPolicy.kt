package com.maino.evolve.copilot

enum class CapabilityState { READY, NEEDS_PERMISSION, NEEDS_USER_APPROVAL, RUNNING, PENDING, BLOCKED, COMPLETE, FAILED }

enum class CopilotCapability {
    DEVICE_OBSERVATION, PHONE_OPTIMIZATION, STORAGE_AUDIT, LOCAL_DUPLICATE_SCAN,
    GOOGLE_DRIVE_AUDIT, GOOGLE_PHOTOS_AUDIT, AUTOMATION_EXECUTION, TERMINAL_MAINTENANCE
}

data class CopilotStatus(
    val capability: CopilotCapability,
    val state: CapabilityState,
    val detail: String,
    val progressPercent: Int? = null
) {
    init { require(progressPercent == null || progressPercent in 0..100) }
}

data class CopilotAction(
    val id: String,
    val capability: CopilotCapability,
    val title: String,
    val rationale: String,
    val requiresPermission: Boolean = false,
    val requiresConfirmation: Boolean = true,
    val destructive: Boolean = false
)

data class CopilotAuthorization(
    val permissionsGranted: Set<CopilotCapability> = emptySet(),
    val approvedActionIds: Set<String> = emptySet(),
    val disabledCapabilities: Set<CopilotCapability> = emptySet()
)

sealed interface CopilotDecision {
    data object Allowed : CopilotDecision
    data class NeedsPermission(val capability: CopilotCapability) : CopilotDecision
    data class NeedsApproval(val actionId: String) : CopilotDecision
    data class Disabled(val capability: CopilotCapability) : CopilotDecision
}

/** Central gate used by autonomous features before any device or account operation. */
object AutonomousCopilotPolicy {
    fun evaluate(action: CopilotAction, authorization: CopilotAuthorization): CopilotDecision {
        if (action.capability in authorization.disabledCapabilities) {
            return CopilotDecision.Disabled(action.capability)
        }
        if (action.requiresPermission && action.capability !in authorization.permissionsGranted) {
            return CopilotDecision.NeedsPermission(action.capability)
        }
        if ((action.requiresConfirmation || action.destructive) &&
            action.id !in authorization.approvedActionIds
        ) {
            return CopilotDecision.NeedsApproval(action.id)
        }
        return CopilotDecision.Allowed
    }
}
