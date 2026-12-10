package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationFlowValidator
import java.security.MessageDigest

data class WorkflowApprovalReceipt(
    val flowId: String,
    val scopeFingerprint: String,
    val approvedAt: Long,
    val approvedCapabilities: Set<String>
)

data class WorkflowApprovalAssessment(
    val approvable: Boolean,
    val scopeFingerprint: String,
    val requiredCapabilities: Set<String>,
    val blockedReasons: List<String>
)

/**
 * Creates a narrow, immutable approval boundary for future runtime execution.
 * Approval never makes an unsupported block executable; it only records consent
 * for the exact validated workflow definition and capability set.
 */
class WorkflowApprovalEngine(
    private val validator: AutomationFlowValidator = AutomationFlowValidator()
) {
    private val allowedTypes = setOf(
        AutomationBlockType.TRIGGER,
        AutomationBlockType.WIFI_CONNECTED,
        AutomationBlockType.WIFI_DISCONNECTED,
        AutomationBlockType.BATTERY_CHANGED,
        AutomationBlockType.POWER_CONNECTED,
        AutomationBlockType.SCREEN_STATE,
        AutomationBlockType.TIME_OF_DAY,
        AutomationBlockType.APP_FOREGROUND,
        AutomationBlockType.CONDITION,
        AutomationBlockType.CHECK_NETWORK,
        AutomationBlockType.CHECK_BATTERY,
        AutomationBlockType.CHECK_CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID,
        AutomationBlockType.CHECK_TIME_RANGE,
        AutomationBlockType.WAIT,
        AutomationBlockType.SET_VARIABLE,
        AutomationBlockType.LOG_EVENT,
        AutomationBlockType.SHOW_NOTIFICATION,
        AutomationBlockType.BRANCH,
        AutomationBlockType.LOOP,
        AutomationBlockType.END
    )

    fun assess(flow: AutomationFlow): WorkflowApprovalAssessment {
        val reasons = mutableListOf<String>()
        val validation = validator.validate(flow)
        validation.issues.forEach { reasons += "${it.code}: ${it.message}" }
        flow.nodes.filter { it.type !in allowedTypes }.forEach { node ->
            reasons += "${node.type.name} is not admitted to the initial approved runtime."
        }
        val capabilities = buildSet {
            if (flow.nodes.any { it.type == AutomationBlockType.SHOW_NOTIFICATION }) {
                add("POST_NOTIFICATIONS")
            }
            if (flow.nodes.any { it.type == AutomationBlockType.APP_FOREGROUND }) {
                add("ACCESSIBILITY_OBSERVATION")
            }
        }
        return WorkflowApprovalAssessment(
            approvable = reasons.isEmpty(),
            scopeFingerprint = fingerprint(flow),
            requiredCapabilities = capabilities,
            blockedReasons = reasons.distinct()
        )
    }

    fun approve(
        flow: AutomationFlow,
        userConfirmed: Boolean,
        approvedAt: Long = System.currentTimeMillis()
    ): Result<WorkflowApprovalReceipt> {
        val assessment = assess(flow)
        if (!assessment.approvable) {
            return Result.failure(IllegalArgumentException(assessment.blockedReasons.joinToString("\n")))
        }
        if (!userConfirmed) {
            return Result.failure(IllegalStateException("Explicit user confirmation is required."))
        }
        return Result.success(
            WorkflowApprovalReceipt(
                flowId = flow.id,
                scopeFingerprint = assessment.scopeFingerprint,
                approvedAt = approvedAt,
                approvedCapabilities = assessment.requiredCapabilities
            )
        )
    }

    fun isCurrent(flow: AutomationFlow, receipt: WorkflowApprovalReceipt): Boolean {
        if (receipt.flowId != flow.id) return false
        val assessment = assess(flow)
        return assessment.approvable &&
            assessment.scopeFingerprint == receipt.scopeFingerprint &&
            assessment.requiredCapabilities == receipt.approvedCapabilities
    }

    private fun fingerprint(flow: AutomationFlow): String {
        val canonical = buildString {
            append(flow.id).append('|').append(flow.name).append('|')
            append(flow.sourceFormat).append('|').append(flow.sourceVersion).append('\n')
            flow.nodes.sortedBy { it.id }.forEach { node ->
                append(node.id).append('|').append(node.type.name).append('|').append(node.title).append('\n')
                node.config.toSortedMap().forEach { (key, value) ->
                    append(key).append('=').append(value).append('\n')
                }
            }
            flow.connections.sortedWith(
                compareBy<com.maino.evolve.automation.AutomationConnection> { it.fromNodeId }
                    .thenBy { it.fromPort }.thenBy { it.toNodeId }
            ).forEach { edge ->
                append(edge.fromNodeId).append('|').append(edge.fromPort).append('|')
                    .append(edge.toNodeId).append('\n')
            }
            flow.variables.toSortedMap().forEach { (key, value) ->
                append("var:").append(key).append('=').append(value).append('\n')
            }
            flow.constraints.sorted().forEach { append("constraint:").append(it).append('\n') }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
