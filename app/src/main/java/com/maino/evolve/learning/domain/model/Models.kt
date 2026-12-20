package com.maino.evolve.learning.domain.model

import java.time.Instant
import java.util.UUID

enum class EventType {
    APP_FOREGROUND, APP_BACKGROUND, UI_CLICK, UI_SCROLL, UI_FOCUS,
    NOTIFICATION_POSTED, NOTIFICATION_REMOVED, NOTIFICATION_ACTION,
    SCREEN_ON, SCREEN_OFF, LOCATION_ENTER, LOCATION_EXIT,
    CONNECTIVITY_CHANGE, BATTERY_LEVEL, TIME_TICK, CUSTOM
}

data class ActivityEvent(
    val id: Long = 0,
    val timestamp: Instant,
    val type: EventType,
    val packageName: String? = null,
    val className: String? = null,
    val viewIdResourceName: String? = null,
    val notificationKey: String? = null,
    val actionId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val extras: Map<String, String> = emptyMap(),
    val sessionId: String? = null
)

data class ActivitySession(
    val sessionId: String,
    val start: Instant,
    val end: Instant,
    val events: List<ActivityEvent>,
    val primaryPackage: String?,
    val durationMs: Long
)

data class NormalisedAction(
    val type: EventType,
    val packageName: String?,
    val semanticLabel: String,
    val parameters: Map<String, String> = emptyMap()
)

enum class TriggerKind {
    TIME_OF_DAY, DAY_OF_WEEK, LOCATION, NOTIFICATION,
    APP_TRANSITION, DEVICE_STATE, MANUAL
}

data class TriggerCandidate(
    val kind: TriggerKind,
    val description: String,
    val confidence: Float
)

data class TimeWindow(
    val startHour: Int,
    val endHour: Int,
    val daysOfWeek: Set<Int> = (1..7).toSet()
) {
    init {
        require(startHour in 0..23)
        require(endHour in 0..23)
        require(daysOfWeek.all { it in 1..7 })
    }
}

data class GeoFenceHint(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float
)

enum class EvidenceQuality {
    APP_TRANSITION_ONLY,
    UI_INTERACTION,
    MIXED
}

data class CandidatePattern(
    val id: String = UUID.randomUUID().toString(),
    val sequence: List<NormalisedAction>,
    val support: Int,
    val confidence: Float,
    val possibleTriggers: List<TriggerCandidate>,
    val inferredPurpose: String?,
    val timeOfDayHint: TimeWindow?,
    val locationHint: GeoFenceHint?,
    val firstSeen: Instant,
    val lastSeen: Instant,
    val evidenceQuality: EvidenceQuality = EvidenceQuality.MIXED
)

enum class RiskLevel { LOW, MEDIUM, HIGH }

data class TriggerSpec(
    val kind: TriggerKind,
    val description: String,
    val parameters: Map<String, String> = emptyMap()
)

data class ConditionSpec(
    val description: String,
    val expression: String? = null
)

data class ActionSpec(
    val type: String,
    val description: String,
    val parameters: Map<String, String> = emptyMap(),
    val risk: RiskLevel = RiskLevel.LOW
)

data class AutomationProposal(
    val id: String = UUID.randomUUID().toString(),
    val patternId: String,
    val title: String,
    val explanation: String,
    val trigger: TriggerSpec,
    val conditions: List<ConditionSpec>,
    val actions: List<ActionSpec>,
    val requiredPermissions: List<String>,
    val confidence: Float,
    val riskLevel: RiskLevel,
    val editable: Boolean = true,
    val createdAt: Instant = Instant.now()
)

enum class ProposalStatus { PENDING, APPROVED, REJECTED, DISMISSED, DEPLOYED }

data class ObservationConfig(
    val maxDurationMinutes: Int = 20,
    val recordAccessibility: Boolean = false,
    val recordNotifications: Boolean = false,
    val recordLocation: Boolean = false,
    val retentionDays: Int = 21
) {
    init {
        require(maxDurationMinutes in 1..120)
        require(retentionDays in 1..365)
    }
}
