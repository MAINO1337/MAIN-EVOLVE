package com.maino.evolve.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.EventRepository
import com.maino.evolve.data.EvolveSettingsRepository
import com.maino.evolve.data.GenomeRecord
import com.maino.evolve.data.GenomeRepository
import com.maino.evolve.data.WorkflowRecord
import com.maino.evolve.data.WorkflowRepository
import com.maino.evolve.data.WorkflowRunJournal
import com.maino.evolve.data.WorkflowRunRecord
import com.maino.evolve.di.createApprovedWorkflowDispatcher
import com.maino.evolve.engine.ApprovedWorkflowDispatcher
import com.maino.evolve.engine.SafeFlowExecutionResult
import com.maino.evolve.engine.WorkflowAdmissionRequest
import com.maino.evolve.engine.WorkflowRunTerminalState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EvolveUiState(
    val events: List<DeviceEvent> = emptyList(),
    val learningEvents: List<DeviceEvent> = emptyList(),
    val totalEventCount: Int = 0,
    val workflows: List<WorkflowRecord> = emptyList(),
    val genomes: List<GenomeRecord> = emptyList(),
    val runtimeRunHistory: List<WorkflowRunRecord> = emptyList(),
    val observationEnabled: Boolean = false,
    val appActivityObservationEnabled: Boolean = false,
    val notificationPermissionPrompted: Boolean = false,
    val usageAccessGranted: Boolean = false
)

private data class EventState(
    val events: List<DeviceEvent>,
    val learningEvents: List<DeviceEvent>,
    val totalEventCount: Int
)

private data class RecordState(
    val workflows: List<WorkflowRecord>,
    val genomes: List<GenomeRecord>,
    val runHistory: List<WorkflowRunRecord>
)

class EvolveViewModel(
    private val eventRepository: EventRepository,
    private val workflowRepository: WorkflowRepository,
    private val genomeRepository: GenomeRepository,
    private val runJournal: WorkflowRunJournal,
    private val approvedDispatcher: ApprovedWorkflowDispatcher,
    private val settingsRepository: EvolveSettingsRepository
) : ViewModel() {
    private val usageAccessGranted = MutableStateFlow(false)
    private val recovery = CompletableDeferred<Result<Unit>>()

    private val eventState = combine(
        eventRepository.observeRecentEvents(),
        eventRepository.observeLearningEvents(),
        eventRepository.observeEventCount()
    ) { events, learningEvents, count ->
        EventState(events, learningEvents, count)
    }

    private val recordState = combine(
        workflowRepository.observeWorkflows(),
        genomeRepository.observeRecent(),
        runJournal.observeRecent()
    ) { workflows, genomes, runs ->
        RecordState(workflows, genomes, runs)
    }

    val uiState: StateFlow<EvolveUiState> = combine(
        eventState,
        recordState,
        settingsRepository.settings,
        usageAccessGranted
    ) { events, records, settings, usage ->
        EvolveUiState(
            events = events.events,
            learningEvents = events.learningEvents,
            totalEventCount = events.totalEventCount,
            workflows = records.workflows,
            genomes = records.genomes,
            runtimeRunHistory = records.runHistory,
            observationEnabled = settings.observationEnabled,
            appActivityObservationEnabled = settings.appActivityObservationEnabled,
            notificationPermissionPrompted = settings.notificationPermissionPrompted,
            usageAccessGranted = usage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EvolveUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val result = try {
                runJournal.recoverInterrupted()
                runJournal.prune()
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                recovery.cancel(cancelled)
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            recovery.complete(result)
        }
        viewModelScope.launch(Dispatchers.IO) {
            eventRepository.pruneExpired()
        }
    }

    fun setUsageAccessGranted(granted: Boolean) {
        usageAccessGranted.value = granted
    }

    fun setObservationEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setObservationEnabled(enabled) }
    }

    fun setAppActivityObservationEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAppActivityObservationEnabled(enabled) }
    }

    suspend fun currentSettings() = settingsRepository.current()

    suspend fun markNotificationPermissionPrompted() {
        settingsRepository.markNotificationPermissionPrompted()
    }

    fun evolveFromCurrentDrafts() {
        viewModelScope.launch {
            genomeRepository.evolveFromDrafts(uiState.value.workflows)
        }
    }

    suspend fun createStarterWorkflow() = workflowRepository.createStarterWorkflow()

    suspend fun saveInferredDraft(name: String, steps: List<String>, purpose: String) =
        workflowRepository.saveInferredDraft(name, steps, purpose)

    suspend fun updateInferredDraft(id: String, name: String, steps: List<String>, purpose: String) =
        workflowRepository.updateInferredDraft(id, name, steps, purpose)

    suspend fun transitionWorkflowStatus(id: String, status: String) =
        workflowRepository.transitionStatus(id, status)

    suspend fun saveAutomationFlow(flow: AutomationFlow) = workflowRepository.saveFlow(flow)

    suspend fun deleteWorkflow(id: String) = workflowRepository.delete(id)

    suspend fun clearHistory() = eventRepository.clearAll()

    suspend fun runLocalFlow(
        flow: AutomationFlow,
        variables: Map<String, String>
    ): SafeFlowExecutionResult {
        val recoveryResult = recovery.await()
        if (recoveryResult.isFailure) {
            val reason = "Run history recovery failed: ${recoveryResult.exceptionOrNull()?.message ?: "unknown error"}"
            return SafeFlowExecutionResult(
                completed = false,
                trace = listOf("BLOCKED: $reason"),
                variables = variables,
                blockedReason = reason
            )
        }
        val storedWorkflow = workflowRepository.getById(flow.id)
        val request = WorkflowAdmissionRequest(
            workflowId = flow.id,
            lifecycleStatus = storedWorkflow?.status ?: "DRAFT",
            manualInvocation = true,
            triggerEnabled = false,
            triggerMatched = false,
            nowMillis = System.currentTimeMillis(),
            userApprovalCurrent = true
        )
        val dispatch = approvedDispatcher.dispatch(
            request = request,
            flow = flow,
            trigger = "MANUAL",
            initialVariables = variables
        )
        return dispatch.execution ?: SafeFlowExecutionResult(
            completed = false,
            trace = listOf("BLOCKED: ${dispatch.throttleReason ?: dispatch.admission.reason}"),
            variables = variables,
            blockedReason = dispatch.throttleReason ?: dispatch.admission.reason
        )
    }
}
