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

/** Approval is bound to an exact validated graph and a narrow capability set. */
class WorkflowApprovalEngine(
    private val validator: AutomationFlowValidator = AutomationFlowValidator()
) {
    private val allowedTypes = setOf(
        AutomationBlockType.TRIGGER,
        AutomationBlockType.WIFI_CONNECTED,
        AutomationBlockType.WIFI_DISCONNECTED,
        AutomationBlockType.NETWORK_AVAILABLE,
        AutomationBlockType.NETWORK_LOST,
        AutomationBlockType.NETWORK_VALIDATED,
        AutomationBlockType.NETWORK_UNVALIDATED,
        AutomationBlockType.BATTERY_CHANGED,
        AutomationBlockType.POWER_CONNECTED,
        AutomationBlockType.POWER_DISCONNECTED,
        AutomationBlockType.SCREEN_STATE,
        AutomationBlockType.TIME_OF_DAY,
        AutomationBlockType.APP_FOREGROUND,
        AutomationBlockType.SIGNIFICANT_MOTION,
        AutomationBlockType.DEVICE_PICKUP,
        AutomationBlockType.NOTIFICATION_RECEIVED,
        AutomationBlockType.CONDITION,
        AutomationBlockType.CHECK_NETWORK,
        AutomationBlockType.CHECK_BATTERY,
        AutomationBlockType.CHECK_CHARGING,
        AutomationBlockType.CHECK_WIFI_SSID,
        AutomationBlockType.CHECK_TIME_RANGE,
        AutomationBlockType.WAIT,
        AutomationBlockType.SET_VARIABLE,
        AutomationBlockType.LOG_EVENT,
        AutomationBlockType.UI_TAP_NODE,
        AutomationBlockType.UI_SET_TEXT,
        AutomationBlockType.UI_SET_CHECKED,
        AutomationBlockType.UI_SCROLL,
        AutomationBlockType.UI_GLOBAL_ACTION,
        AutomationBlockType.BRANCH,
        AutomationBlockType.LOOP,
        AutomationBlockType.END
    )

    fun assess(flow: AutomationFlow): WorkflowApprovalAssessment {
        val reasons = mutableListOf<String>()
        validator.validate(flow).issues.forEach { reasons += "${it.code}: ${it.message}" }
        flow.nodes.filter { it.type !in allowedTypes }.forEach { node ->
            reasons += "${node.type.name} is not admitted to the initial approved runtime."
        }
        val capabilities = buildSet {
            if (flow.nodes.any { it.type == AutomationBlockType.APP_FOREGROUND }) {
                add("ACCESSIBILITY_OBSERVATION")
            }
            if (flow.nodes.any { it.type == AutomationBlockType.NOTIFICATION_RECEIVED }) {
                add("NOTIFICATION_LISTENER_ACCESS")
            }
            if (flow.nodes.any {
                    it.type == AutomationBlockType.UI_TAP_NODE ||
                    it.type == AutomationBlockType.UI_SET_TEXT ||
                    it.type == AutomationBlockType.UI_SET_CHECKED ||
                    it.type == AutomationBlockType.UI_SCROLL ||
                    it.type == AutomationBlockType.UI_GLOBAL_ACTION
                }) {
                add("ACCESSIBILITY_CONTROL")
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
            fun field(value: String) { append(value.length).append(':').append(value) }
            fun endRecord() { append(';') }
            field("flow"); field(flow.id); field(flow.name)
            field(flow.sourceFormat); field(flow.sourceVersion); field(flow.sourcePayloadBase64.orEmpty()); endRecord()
            flow.nodes.sortedBy { it.id }.forEach { node ->
                field("node"); field(node.id); field(node.type.name); field(node.title)
                node.config.toSortedMap().forEach { (key, value) ->
                    field("config"); field(key); field(value)
                }
                field("end-node"); endRecord()
            }
            flow.connections.sortedWith(
                compareBy<com.maino.evolve.automation.AutomationConnection> { it.fromNodeId }
                    .thenBy { it.fromPort }.thenBy { it.toNodeId }
            ).forEach { edge ->
                field("edge"); field(edge.fromNodeId); field(edge.fromPort); field(edge.toNodeId); endRecord()
            }
            flow.variables.toSortedMap().forEach { (key, value) ->
                field("variable"); field(key); field(value); endRecord()
            }
            flow.constraints.sorted().forEach { field("constraint"); field(it); endRecord() }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
