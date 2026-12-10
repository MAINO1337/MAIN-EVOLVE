package com.maino.evolve.automate

import java.util.Locale

data class AutomateThisReview(
    val titleSuggestion: String,
    val purposeHypothesis: String,
    val purposeConfidence: Double,
    val recurrenceHypothesis: String,
    val observedApps: List<String>,
    val steps: List<String>,
    val fingerprint: String,
    val observationCount: Int
)

object AutomateThisInference {
    fun fingerprint(observations: List<AutomateThisObservation>): String {
        val canonical = observations.joinToString("|") {
            "${it.packageName}:${it.eventType}:${it.viewId.ifBlank { it.className }}"
        }
        return canonical.hashCode().toUInt().toString(16)
    }

    fun review(
        observations: List<AutomateThisObservation>,
        matchingPreviousStarts: List<Long>
    ): AutomateThisReview {
        val apps = observations.map { it.packageName }.filter { it.isNotBlank() }.distinct()
        val ids = observations.map { it.viewId.lowercase(Locale.ROOT) }.filter { it.isNotBlank() }
        val purpose = when {
            ids.any { it.contains("wifi") || it.contains("network") } -> "Likely purpose: change or manage a network connection."
            ids.any { it.contains("download") || it.contains("save") || it.contains("export") } -> "Likely purpose: save or export information."
            ids.any { it.contains("search") || it.contains("query") } -> "Likely purpose: search for information."
            ids.any { it.contains("login") || it.contains("sign_in") || it.contains("signin") } -> "Likely purpose: sign in to an app or service."
            ids.any { it.contains("share") || it.contains("send") } -> "Likely purpose: share or send information."
            else -> "Purpose is uncertain: the observed screen identifiers do not establish why you performed this task."
        }
        val confidence = when {
            purpose.startsWith("Purpose is uncertain") -> 0.20
            ids.any { it.contains("wifi") || it.contains("network") || it.contains("download") || it.contains("search") || it.contains("login") } -> 0.62
            else -> 0.35
        }
        val recurrence = when {
            matchingPreviousStarts.size < 2 ->
                "Not enough repeat observations to predict when this task happens again. I will refine this after matching demonstrations."
            else -> {
                val intervals = matchingPreviousStarts.zipWithNext { a, b -> b - a }.filter { it > 0 }
                if (intervals.isEmpty()) "The task has repeated, but its interval is not yet reliable."
                else {
                    val sorted = intervals.sorted()
                    val median = sorted[sorted.size / 2]
                    "Observed repeat interval: approximately " + formatInterval(median) +
                        ". This is a pattern, not a guaranteed schedule."
                }
            }
        }
        val appLabel = apps.firstOrNull()?.substringAfterLast('.') ?: "device"
        val steps = observations.map { observation ->
            val target = observation.viewId.ifBlank { observation.className.substringAfterLast('.') .ifBlank { "unnamed control" } }
            (if (observation.eventType == "SCREEN") "Opened screen" else "Tapped control") +
                " '$target' in ${observation.packageName.substringAfterLast('.')}"
        }.distinct()
        return AutomateThisReview(
            titleSuggestion = "Task in $appLabel",
            purposeHypothesis = purpose,
            purposeConfidence = confidence,
            recurrenceHypothesis = recurrence,
            observedApps = apps,
            steps = steps,
            fingerprint = fingerprint(observations),
            observationCount = observations.size
        )
    }

    private fun formatInterval(milliseconds: Long): String {
        val minutes = milliseconds / 60_000
        return when {
            minutes < 60 -> "$minutes minutes"
            minutes < 24 * 60 -> "${minutes / 60} hours"
            else -> "${minutes / (24 * 60)} days"
        }
    }
}
