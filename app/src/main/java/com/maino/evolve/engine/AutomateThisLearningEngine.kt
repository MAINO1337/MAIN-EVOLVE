package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class AutomateThisLearningReport(
    val analysedEventCount: Int,
    val sequences: List<PatternSequence>,
    val recurrencePredictions: List<RecurrencePrediction>,
    val taskSessions: List<TaskSession>,
    val activityHypotheses: List<ActivityHypothesis>,
    val recurringTaskPatterns: List<RecurringTaskPattern>,
    val draftOpportunities: List<AutomationOpportunity>
)

/**
 * Offline analysis coordinator for Automate This.
 *
 * Produces evidence-backed learning candidates only. It never executes
 * device actions, changes settings, or schedules background work.
 */
class AutomateThisLearningEngine(
    private val sequenceDetector: SequencePatternDetector = SequencePatternDetector(),
    private val recurrenceAnalyzer: RecurrenceAnalyzer = RecurrenceAnalyzer(),
    private val opportunityEngine: OpportunityEngine = OpportunityEngine(),
    private val taskSessionAnalyzer: TaskSessionAnalyzer = TaskSessionAnalyzer(),
    private val activityInferenceEngine: ActivityInferenceEngine = ActivityInferenceEngine(),
    private val recurringTaskPatternAnalyzer: RecurringTaskPatternAnalyzer = RecurringTaskPatternAnalyzer()
) {
    fun analyse(
        events: List<DeviceEvent>,
        minimumSequenceOccurrences: Int = 2,
        maximumSequenceGapMillis: Long = SequencePatternDetector.DEFAULT_MAXIMUM_GAP_MILLIS,
        minimumRecurrenceObservations: Int = 3
    ): AutomateThisLearningReport {
        val validEvents = events.filter { it.timestamp > 0L && it.type.isNotBlank() }
        val sequences = sequenceDetector.detect(
            validEvents,
            minimumOccurrences = minimumSequenceOccurrences,
            maximumGapMillis = maximumSequenceGapMillis
        )
        val sessions = taskSessionAnalyzer.analyse(validEvents)
        val activityHypotheses = activityInferenceEngine.infer(sessions)
        val recurringTaskPatterns = recurringTaskPatternAnalyzer.analyse(sessions)
        // App foreground signals are package-specific. Recurrence is derived
        // from package-aware session patterns rather than a generic event-type bucket.
        val recurrence = recurrenceAnalyzer.analyze(
            validEvents.filter { it.type != "APP_FOREGROUND" },
            minimumObservations = minimumRecurrenceObservations
        )
        return AutomateThisLearningReport(
            analysedEventCount = validEvents.size,
            sequences = sequences,
            recurrencePredictions = recurrence,
            taskSessions = sessions,
            activityHypotheses = activityHypotheses,
            recurringTaskPatterns = recurringTaskPatterns,
            draftOpportunities = opportunityEngine.suggest(sequences)
        )
    }
}
