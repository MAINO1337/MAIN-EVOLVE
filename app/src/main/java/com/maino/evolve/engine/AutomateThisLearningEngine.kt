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
 * Autonomous history and explicit user captures are separate evidence streams.
 * It never executes device actions, changes settings, or schedules background work.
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
        val captureWindows = TaskCaptureWindowSelector.all(validEvents)
        val capture = captureWindows.lastOrNull()

        // Split the autonomous timeline at every explicit capture boundary. Merely
        // filtering capture records is insufficient: otherwise events immediately
        // before and after a capture could be falsely treated as adjacent.
        val autonomousSegments = splitAutonomousSegments(validEvents)
        val analysisEvents = autonomousSegments.flatten()
        val captureEvents = capture?.events.orEmpty()

        // Mine repeated sequences per bounded task session, not across the
        // entire autonomous timeline. Otherwise a daily routine appears only
        // once because the detector sees all days as one long segment.
        val sessions = autonomousSegments.flatMap { taskSessionAnalyzer.analyse(it) }
        val backgroundSequences = aggregateAutonomousSequences(
            sessions.map { it.events },
            minimumSequenceOccurrences,
            maximumSequenceGapMillis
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

        val activityHypotheses = activityInferenceEngine.infer(sessions)
        val recurringTaskPatterns = recurringTaskPatternAnalyzer.analyse(sessions)
        val recurrence = recurrenceAnalyzer.analyze(
            analysisEvents,
            minimumObservations = minimumRecurrenceObservations
        )
        val capturedUiOpportunity = if (capture?.endedAt != null) {
            opportunityEngine.suggestCapturedUiTask(captureEvents)
        } else null
        val captureOnlySequences = captureSequences.filterNot { captured ->
            backgroundSequences.any { background ->
                background.firstEventType == captured.firstEventType &&
                    background.secondEventType == captured.secondEventType
            }
        }
        val draftOpportunities = listOfNotNull(capturedUiOpportunity) +
            opportunityEngine.suggest(backgroundSequences, analysisEvents) +
            opportunityEngine.suggest(captureOnlySequences, captureEvents)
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

    private fun splitAutonomousSegments(events: List<DeviceEvent>): List<List<DeviceEvent>> {
        val ordered = events.sortedWith(compareBy<DeviceEvent> { it.timestamp }
            .thenBy { when (it.type) {
                "TASK_CAPTURE_STARTED" -> 0
                "TASK_CAPTURE_STOPPED" -> 2
                else -> 1
            } }
            .thenBy { it.id })
        val segments = mutableListOf<List<DeviceEvent>>()
        var current = mutableListOf<DeviceEvent>()
        var capturing = false
        fun flush() {
            if (current.isNotEmpty()) segments += current.toList()
            current = mutableListOf()
        }
        for (event in ordered) {
            when (event.type) {
                "TASK_CAPTURE_STARTED" -> {
                    flush()
                    capturing = true
                }
                "TASK_CAPTURE_STOPPED" -> {
                    if (capturing) flush()
                    capturing = false
                }
                else -> if (!capturing && !TaskCaptureWindowSelector.isControlEvent(event.type)) {
                    current += event
                }
            }
        }
        flush()
        return segments
    }

    private fun aggregateAutonomousSequences(
        segments: List<List<DeviceEvent>>,
        minimumOccurrences: Int,
        maximumGapMillis: Long
    ): List<PatternSequence> {
        require(minimumOccurrences >= 2) { "minimumSequenceOccurrences must be at least 2" }
        val occurrences = segments.flatMap { segment ->
            sequenceDetector.detectSingleOccurrence(segment, maximumGapMillis)
        }.groupingBy { it.firstEventType to it.secondEventType }.fold(0) { count, pattern -> count + pattern.occurrences }
        return occurrences.entries.mapNotNull { (pair, count) ->
            if (count < minimumOccurrences) null
            else PatternSequence(pair.first, pair.second, count,
                (count.toDouble() / (count + 1)).coerceAtMost(0.9))
        }.sortedWith(compareByDescending<PatternSequence> { it.occurrences }.thenBy { it.key })
    }
}
