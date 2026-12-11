package com.maino.evolve.engine

enum class WorkflowRisk { LOCAL_READ_ONLY, LOCAL_RECORD, EXTERNAL_SIDE_EFFECT, UNSUPPORTED }

data class WorkflowSafetyResult(
    val allowedInSandbox: Boolean,
    val requiresUserApproval: Boolean,
    val executableInCurrentBuild: Boolean,
    /** True only when a real, enforced approval workflow exists in this build. */
    val approvalPathAvailable: Boolean = false,
    val risk: WorkflowRisk,
    val reason: String
)

/** Allow-list classifier only. No workflow execution is implemented in this build. */
class WorkflowSafetyGate {
    private val localReadOnly = setOf("CHECK", "CHECK_NETWORK", "CHECK_BATTERY", "WAIT")
    private val localRecord = setOf("RECORD_EVENT", "LABEL_RESULT")
    private val external = setOf("OPEN_APP", "OPEN_URL", "SEND_MESSAGE", "CHANGE_SETTING", "TAP", "TYPE")

    fun evaluate(step: String): WorkflowSafetyResult {
        val normalized = step.trim()
        if (normalized.startsWith("TRIGGER:")) {
            val trigger = normalized.removePrefix("TRIGGER:").trim()
            val supported = trigger in setOf("NETWORK_AVAILABLE", "NETWORK_LOST", "POWER_CONNECTED",
                "POWER_DISCONNECTED", "SCREEN_ON", "SCREEN_OFF", "BATTERY_STATE")
            return result(supported, false, if (supported) WorkflowRisk.LOCAL_READ_ONLY else WorkflowRisk.UNSUPPORTED,
                if (supported) "Recognised local event trigger." else "Unknown trigger; not admitted to the sandbox.")
        }
        if (normalized == "END") return result(true, false, WorkflowRisk.LOCAL_READ_ONLY, "Workflow terminator.")
        if (normalized.startsWith("EXTERNAL:")) return result(false, true, WorkflowRisk.EXTERNAL_SIDE_EFFECT,
            "External side effects are blocked; a reviewed approval path is required.")
        if (normalized in localReadOnly) return result(true, false, WorkflowRisk.LOCAL_READ_ONLY, "Read-only local operation.")
        if (normalized in localRecord) return result(true, false, WorkflowRisk.LOCAL_RECORD, "Local database operation.")
        if (normalized in external) return result(false, true, WorkflowRisk.EXTERNAL_SIDE_EFFECT,
            "This operation can affect the device or communicate externally and is blocked.")
        return result(false, false, WorkflowRisk.UNSUPPORTED, "Operation is not on the sandbox allow-list.")
    }

    private fun result(allowed: Boolean, approval: Boolean, risk: WorkflowRisk, reason: String) =
        WorkflowSafetyResult(
            allowedInSandbox = allowed,
            requiresUserApproval = approval,
            executableInCurrentBuild = false,
            approvalPathAvailable = false,
            risk = risk,
            reason = reason
        )
}
