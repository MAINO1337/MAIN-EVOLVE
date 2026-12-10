package com.maino.evolve.automate

/**
 * Structural event matching for Automate This.
 * The candidate must end on the newest event; a small number of unrelated
 * accessibility events may occur between demonstrated steps.
 */
object AutomateThisSequenceMatcher {
    fun eventKey(observation: AutomateThisObservation): String {
        val target = observation.viewId.ifBlank { observation.className }
        return listOf(observation.packageName, observation.eventType, target).joinToString("|")
    }

    fun matchesTrailingSequence(observedKeys: List<String>, templateKeys: List<String>): Boolean {
        if (templateKeys.isEmpty() || observedKeys.size < templateKeys.size) return false
        return observedKeys.takeLast(templateKeys.size) == templateKeys
    }

    fun matchesRecentSequence(
        observations: List<AutomateThisObservation>,
        templateKeys: List<String>,
        maxSkippedEvents: Int = 2,
        maxGapMillis: Long = 30_000L
    ): Boolean {
        if (templateKeys.isEmpty() || observations.isEmpty() || maxSkippedEvents < 0 || maxGapMillis <= 0L) return false
        if (eventKey(observations.last()) != templateKeys.last()) return false
        if (templateKeys.size == 1) return true

        var templateIndex = templateKeys.lastIndex - 1
        var newerMatchedAt = observations.last().timestamp
        var skipped = 0
        for (index in observations.lastIndex - 1 downTo 0) {
            val observation = observations[index]
            if (eventKey(observation) == templateKeys[templateIndex]) {
                val gap = newerMatchedAt - observation.timestamp
                if (gap < 0L || gap > maxGapMillis) return false
                newerMatchedAt = observation.timestamp
                templateIndex--
                if (templateIndex < 0) return true
            } else {
                skipped++
                if (skipped > maxSkippedEvents) return false
            }
        }
        return false
    }
}
