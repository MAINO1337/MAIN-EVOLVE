package com.maino.evolve.learning.domain.proposal

import com.maino.evolve.learning.domain.model.*

/**
 * Converts an observed pattern into a reviewable proposal.
 * This class never executes actions or grants permissions.
 */
class ProposalGenerator {
    fun generate(pattern: CandidatePattern): AutomationProposal {
        require(pattern.sequence.isNotEmpty()) { "A proposal needs at least one observed action." }
        require(pattern.confidence in 0f..1f)
        val triggerCandidate = pattern.possibleTriggers
            .filter { it.confidence in 0f..1f }
            .maxByOrNull { it.confidence }
            ?: TriggerCandidate(TriggerKind.MANUAL, "Start manually", 0.3f)

        val actions = pattern.sequence.map { action ->
            ActionSpec(
                type = actionType(action.type),
                description = action.semanticLabel.take(120),
                parameters = buildMap {
                    action.packageName?.let { put("package", it) }
                    action.parameters.forEach { (key, value) ->
                        if (key.length <= 48 && value.length <= 128) put(key, value)
                    }
                },
                risk = assessRisk(action)
            )
        }
        val risk = actions.maxByOrNull { it.risk.ordinal }?.risk ?: RiskLevel.LOW
        val proposalConfidence = when (pattern.evidenceQuality) {
            EvidenceQuality.APP_TRANSITION_ONLY -> minOf(pattern.confidence, 0.55f)
            EvidenceQuality.UI_INTERACTION -> minOf(pattern.confidence, 0.85f)
            EvidenceQuality.MIXED -> pattern.confidence
        }
        val permissions = buildSet {
            if (actions.any { it.type == "StartActivity" }) add("PACKAGE_VISIBILITY")
            if (actions.any { it.type == "NotificationAction" }) add("NOTIFICATION_LISTENER_USER_ENABLEMENT")
            // UI replay is intentionally not emitted as an executable action.
        }.toList()

        val triggerParameters = buildMap {
            pattern.timeOfDayHint?.let { window ->
                put("startHour", window.startHour.toString())
                put("endHour", window.endHour.toString())
                put("daysOfWeek", window.daysOfWeek.sorted().joinToString(","))
            }
            if (triggerCandidate.kind == TriggerKind.APP_TRANSITION) {
                pattern.sequence.firstOrNull()?.packageName?.let { put("package", it) }
            }
        }
        val title = pattern.inferredPurpose?.take(60)?.takeIf { it.isNotBlank() }
            ?: "Discovered routine"
        return AutomationProposal(
            patternId = pattern.id,
            title = title,
            explanation = buildString {
                append("Observed in ${pattern.support} separate sessions. ")
                append("Estimated confidence: ${(proposalConfidence * 100).toInt()}%. ")
                pattern.inferredPurpose?.let { append(it) }
                when (pattern.evidenceQuality) {
                    EvidenceQuality.APP_TRANSITION_ONLY ->
                        append(" Only app foreground/background transitions were observed; this may be ordinary app switching rather than a repeatable task.")
                    EvidenceQuality.UI_INTERACTION ->
                        append(" Interaction metadata was observed, but no screen text or typed content was collected.")
                    EvidenceQuality.MIXED -> Unit
                }
                pattern.timeOfDayHint?.let {
                    append(" Usually around ${it.startHour}:00–${it.endHour}:00.")
                }
                append(" Review and edit before enabling.")
            },
            trigger = TriggerSpec(triggerCandidate.kind, triggerCandidate.description, triggerParameters),
            conditions = emptyList(),
            actions = actions,
            requiredPermissions = permissions,
            confidence = proposalConfidence,
            riskLevel = risk,
            editable = true
        )
    }

    private fun actionType(type: EventType): String = when (type) {
        EventType.APP_FOREGROUND -> "StartActivity"
        EventType.NOTIFICATION_ACTION -> "NotificationAction"
        EventType.UI_CLICK -> "ObservedUiInteraction"
        else -> "ObservedDeviceEvent"
    }

    private fun assessRisk(action: NormalisedAction): RiskLevel {
        val packageName = action.packageName.orEmpty().lowercase()
        return when {
            listOf("bank", "pay", "wallet", "password", "auth").any(packageName::contains) -> RiskLevel.HIGH
            action.type == EventType.UI_CLICK -> RiskLevel.HIGH
            action.type == EventType.NOTIFICATION_ACTION -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
    }
}
