package com.maino.evolve.automate

/** Exact structural sequence matching; no visible UI text is inspected. */
object AutomateThisSequenceMatcher {
    fun eventKey(observation: AutomateThisObservation): String {
        val target = observation.viewId.ifBlank { observation.className }
        return listOf(observation.packageName, observation.eventType, target).joinToString("|")
    }
    fun matchesTrailingSequence(observedKeys: List<String>, templateKeys: List<String>): Boolean {
        if (templateKeys.isEmpty() || observedKeys.size < templateKeys.size) return false
        return observedKeys.takeLast(templateKeys.size) == templateKeys
    }
}
