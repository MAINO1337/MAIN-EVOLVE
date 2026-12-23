package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

/**
 * Compact, explainable evidence inventory for the learning review UI.
 * Package identifiers are metadata, never interpreted as task purpose.
 */
data class LearningEvidenceSummary(
    val totalSignals: Int,
    val appForegroundSignals: Int,
    val distinctObservedPackages: Int,
    val sessionCount: Int,
    val earliestTimestamp: Long?,
    val latestTimestamp: Long?,
    val topObservedPackages: List<ObservedPackageCount>
) {
    val appContextCoveragePercent: Int
        get() = if (totalSignals == 0) 0 else
            ((appForegroundSignals.toDouble() / totalSignals.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    companion object {
        private val PACKAGE_PATTERN = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")

        fun build(events: List<DeviceEvent>, report: AutomateThisLearningReport): LearningEvidenceSummary {
            val valid = events.filter { it.timestamp > 0L && it.type.isNotBlank() }
            val packages = valid.asSequence()
                .filter { it.type == "APP_FOREGROUND" }
                .mapNotNull { event ->
                    event.attributes.split(';').asSequence()
                        .map { it.trim() }
                        .mapNotNull { attribute ->
                            val parts = attribute.split('=', limit = 2)
                            if (parts.size != 2 || !parts[0].trim().equals("package", ignoreCase = true)) null
                            else parts[1].trim().takeIf { it.length <= 255 && PACKAGE_PATTERN.matches(it) }
                        }.firstOrNull()
                }
                .toList()
            val topPackages = packages.groupingBy { it }.eachCount()
                .map { (name, count) -> ObservedPackageCount(name, count) }
                .sortedWith(compareByDescending<ObservedPackageCount> { it.observations }.thenBy { it.packageName })
                .take(5)
            return LearningEvidenceSummary(
                totalSignals = valid.size,
                appForegroundSignals = valid.count { it.type == "APP_FOREGROUND" },
                distinctObservedPackages = packages.toSet().size,
                sessionCount = report.taskSessions.size,
                earliestTimestamp = valid.minOfOrNull { it.timestamp },
                latestTimestamp = valid.maxOfOrNull { it.timestamp },
                topObservedPackages = topPackages
            )
        }
    }
}

data class ObservedPackageCount(val packageName: String, val observations: Int)
