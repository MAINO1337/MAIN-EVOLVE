package com.maino.evolve.maps

/**
 * Provider-neutral map and traffic contracts. Provider adapters must respect each
 * provider's terms, attribution, caching limits and API access model.
 */
enum class TrafficSeverity { UNKNOWN, CLEAR, LIGHT, MODERATE, HEAVY, CLOSED }

enum class TrafficProvider {
    OPEN_DATA_FEED,
    TOMTOM,
    HERE,
    GOOGLE_MAPS_HANDOFF,
    WAZE_HANDOFF
}

data class TrafficObservation(
    val provider: TrafficProvider,
    val roadId: String,
    val severity: TrafficSeverity,
    val observedAtMillis: Long,
    val confidence: Double,
    val incidentDescription: String? = null
) {
    init {
        require(roadId.isNotBlank() && roadId.length <= 160)
        require(observedAtMillis >= 0)
        require(confidence in 0.0..1.0)
        require(incidentDescription == null || incidentDescription.length <= 240)
    }
}

data class TrafficRoadState(
    val roadId: String,
    val severity: TrafficSeverity,
    val confidence: Double,
    val sourceCount: Int,
    val newestObservationMillis: Long,
    val sourceNames: Set<TrafficProvider>
)

data class TrafficFusionPolicy(
    val maximumAgeMillis: Long = 5 * 60_000L,
    val minimumConfidence: Double = 0.35,
    val maximumFutureSkewMillis: Long = 30_000L
) {
    init {
        require(maximumAgeMillis in 1_000L..24 * 60 * 60_000L)
        require(minimumConfidence in 0.0..1.0)
        require(maximumFutureSkewMillis in 0L..5 * 60_000L)
    }
}

class TrafficFusionEngine(private val policy: TrafficFusionPolicy = TrafficFusionPolicy()) {
    fun fuse(observations: List<TrafficObservation>, nowMillis: Long): List<TrafficRoadState> {
        require(nowMillis >= 0)
        return observations.asSequence()
            .filter {
                it.confidence >= policy.minimumConfidence &&
                    it.observedAtMillis <= nowMillis + policy.maximumFutureSkewMillis &&
                    nowMillis - it.observedAtMillis <= policy.maximumAgeMillis
            }
            .groupBy { it.roadId }
            .map { (roadId, reports) ->
                val latestByProvider = reports.groupBy { it.provider }.values.map { sameProvider ->
                    sameProvider.maxBy { it.observedAtMillis }
                }
                val weighted = latestByProvider.map { report ->
                    val age = (nowMillis - report.observedAtMillis).coerceAtLeast(0L)
                    val freshness = 1.0 - (age.toDouble() / policy.maximumAgeMillis).coerceIn(0.0, 1.0)
                    val weight = report.confidence * (0.35 + 0.65 * freshness)
                    report to weight
                }
                val severity = weighted
                    .groupBy { it.first.severity }
                    .mapValues { (_, values) -> values.sumOf { it.second } }
                    .maxByOrNull { it.value }?.key ?: TrafficSeverity.UNKNOWN
                val totalWeight = weighted.sumOf { it.second }
                val confidence = if (totalWeight <= 0.0) 0.0 else
                    (weighted.filter { it.first.severity == severity }.sumOf { it.second } / totalWeight)
                TrafficRoadState(
                    roadId = roadId,
                    severity = severity,
                    confidence = confidence.coerceIn(0.0, 1.0),
                    sourceCount = latestByProvider.size,
                    newestObservationMillis = latestByProvider.maxOf { it.observedAtMillis },
                    sourceNames = latestByProvider.map { it.provider }.toSet()
                )
            }
            .sortedWith(compareByDescending<TrafficRoadState> { it.severity.ordinal }
                .thenByDescending { it.confidence })
            .toList()
    }
}

enum class OfflineRegionState { NOT_DOWNLOADED, QUEUED, DOWNLOADING, AVAILABLE, UPDATE_REQUIRED, FAILED }

data class OfflineMapRegion(
    val id: String,
    val displayName: String,
    val countryCode: String,
    val state: OfflineRegionState,
    val downloadedBytes: Long = 0,
    val estimatedBytes: Long? = null,
    val updatedAtMillis: Long? = null
) {
    init {
        require(id.isNotBlank() && id.length <= 120)
        require(displayName.isNotBlank() && displayName.length <= 120)
        require(countryCode.matches(Regex("[A-Z]{2}")))
        require(downloadedBytes >= 0)
        require(estimatedBytes == null || estimatedBytes >= 0)
        require(updatedAtMillis == null || updatedAtMillis >= 0)
        require(state != OfflineRegionState.AVAILABLE || downloadedBytes > 0)
    }

    val progress: Double?
        get() = estimatedBytes?.takeIf { it > 0 }?.let {
            (downloadedBytes.toDouble() / it).coerceIn(0.0, 1.0)
        }
}

data class SmartRouteContext(
    val destinationLabel: String,
    val traffic: List<TrafficRoadState>,
    val offlineMode: Boolean,
    val locationPermissionGranted: Boolean,
    val routingEngineAvailable: Boolean = false
)

data class SmartRouteAdvice(
    val canNavigate: Boolean,
    val trafficAware: Boolean,
    val summary: String,
    val cautions: List<String>
)

class SmartRouteAdvisor {
    fun advise(context: SmartRouteContext): SmartRouteAdvice {
        val cautions = buildList {
            if (!context.locationPermissionGranted) add("Location permission is required for live position and turn guidance.")
            if (!context.routingEngineAvailable) add("In-app route calculation is not connected yet; use a supported navigation hand-off.")
            if (context.offlineMode) add("Offline mode: live traffic and online rerouting are unavailable.")
            if (context.traffic.isEmpty() && !context.offlineMode) add("No fresh traffic feed is available; route traffic is unknown.")
        }
        val worst = context.traffic.maxByOrNull { it.severity.ordinal }
        val summary = when {
            context.offlineMode -> "Offline navigation requested for ${context.destinationLabel}."
            worst == null -> "Route to ${context.destinationLabel}; traffic status is unknown."
            else -> "Route to ${context.destinationLabel}; busiest reported roads: ${worst.severity.name.lowercase()}."
        }
        return SmartRouteAdvice(
            canNavigate = context.locationPermissionGranted && context.routingEngineAvailable,
            trafficAware = !context.offlineMode && context.traffic.isNotEmpty(),
            summary = summary,
            cautions = cautions
        )
    }
}
