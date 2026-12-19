package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class AutomateThisLearningReport(
    val analysedEventCount: Int,
    val sequences: List<PatternSequence>,
    val recurrencePredictions: List<RecurrencePrediction>,
    val taskSessions: List<TaskSession>,
    val activityHypotheses: List<ActivityHypothesis>,
    val recurringTaskPatterns: List<RecurringTaskPattern>,
    val draftOpportunities: List<AutomationOpportunity>,
    val captureActive: Boolean = false,
    val captureEventCount: Int = 0,
    val captureStartTimestamp: Long? = null,
    val captureCompleted: Boolean = false,
    val triggerTimingSuggestions: List<TriggerTimingSuggestion> = emptyList()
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
    private val recurringTaskPatternAnalyzer: RecurringTaskPatternAnalyzer = RecurringTaskPatternAnalyzer(),
    private val triggerTimingPredictor: TriggerTimingPredictor = TriggerTimingPredictor()
) {
    fun analyse(
        events: List<DeviceEvent>,
        minimumSequenceOccurrences: Int = 2,
        maximumSequenceGapMillis: Long = SequencePatternDetector.DEFAULT_MAXIMUM_GAP_MILLIS,
        minimumRecurrenceObservations: Int = 3
    ): AutomateThisLearningReport {
        val validEvents = events.filter { it.timestamp > 0L && it.type.isNotBlank() }
        val capture = TaskCaptureWindowSelector.latest(validEvents)
        // Keep autonomous habit learning active across the full local history.
        // The explicit capture is analyzed separately at a one-observation
        // threshold so a single performed task can be reviewed without being
        // misrepresented as a recurring habit.
        val analysisEvents = validEvents.filterNot { TaskCaptureWindowSelector.isControlEvent(it.type) }
        val captureEvents = capture?.events.orEmpty()
            .filterNot { TaskCaptureWindowSelector.isControlEvent(it.type) }
        val backgroundSequences = sequenceDetector.detect(
            analysisEvents,
            minimumOccurrences = minimumSequenceOccurrences,
            maximumGapMillis = maximumSequenceGapMillis
        )
        val captureSequences = if (capture != null) {
            sequenceDetector.detectSingleOccurrence(captureEvents, maximumGapMillis = maximumSequenceGapMillis)
        } else emptyList()
        val sequences = (backgroundSequences + captureSequences)
            .groupBy { it.firstEventType to it.secondEventType }
            .values
            .map { candidates ->
                candidates.maxWith(compareBy<PatternSequence> { it.occurrences }.thenBy { it.confidence })
            }
            .sortedWith(compareByDescending<PatternSequence> { it.occurrences }.thenBy { it.key })
        val sessions = taskSessionAnalyzer.analyse(analysisEvents)
        val activityHypotheses = activityInferenceEngine.infer(sessions)
        val recurringTaskPatterns = recurringTaskPatternAnalyzer.analyse(sessions)
        val recurrence = recurrenceAnalyzer.analyze(
            analysisEvents,
            minimumObservations = minimumRecurrenceObservations
        )
        val capturedUiOpportunity = if (capture?.endedAt != null) {
            opportunityEngine.suggestCapturedUiTask(captureEvents)
        } else null
        val draftOpportunities = listOfNotNull(capturedUiOpportunity) +
            opportunityEngine.suggest(sequences, analysisEvents)
        val timingEvents = analysisEvents.filter {
            it.type in TriggerTimingPredictor.SUPPORTED_TIMING_EVENT_TYPES
        }
        return AutomateThisLearningReport(
            analysedEventCount = analysisEvents.size,
            sequences = sequences,
            recurrencePredictions = recurrence,
            taskSessions = sessions,
            activityHypotheses = activityHypotheses,
            recurringTaskPatterns = recurringTaskPatterns,
            draftOpportunities = draftOpportunities,
            captureActive = capture?.active ?: false,
            captureEventCount = captureEvents.size,
            captureStartTimestamp = capture?.startedAt,
            captureCompleted = capture?.endedAt != null,
            triggerTimingSuggestions = triggerTimingPredictor.suggest(timingEvents)
        )
    }
}
