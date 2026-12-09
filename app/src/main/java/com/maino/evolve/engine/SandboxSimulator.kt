package com.maino.evolve.engine

data class SimulationState(
    val networkAvailable: Boolean = true,
    val batteryPercent: Int = 75,
    val charging: Boolean = false,
    val screenOn: Boolean = true,
    val simulatedRecords: Int = 0
)

data class SimulationResult(
    val completed: Boolean,
    val trace: List<String>,
    val finalState: SimulationState,
    val blockedReason: String? = null
)

/**
 * Executes workflow semantics against immutable in-memory state only.
 * It has no Context, OS service, network, file, or device-action dependency.
 */
class SandboxSimulator(private val safetyGate: WorkflowSafetyGate = WorkflowSafetyGate()) {
    private val validator = ExperimentEngine(safetyGate)

    fun run(
        candidate: WorkflowCandidate,
        simulatedTrigger: String,
        initialState: SimulationState = SimulationState()
    ): SimulationResult {
        val validation = validator.evaluate(listOf(candidate)).single()
        if (!validation.valid) {
            return SimulationResult(false, listOf("BLOCKED: ${validation.explanation}"),
                initialState, validation.explanation)
        }

        var state = initialState
        val trace = mutableListOf<String>()
        var triggerMatched = false
        var ended = false

        for (step in candidate.steps) {
            val decision = safetyGate.evaluate(step)
            if (!decision.allowedInSandbox) {
                return SimulationResult(false, trace + "BLOCKED: ${decision.reason}", state, decision.reason)
            }
            when {
                step.startsWith("TRIGGER:") -> {
                    val expected = step.removePrefix("TRIGGER:").trim()
                    triggerMatched = expected == simulatedTrigger
                    trace += if (triggerMatched) "TRIGGER MATCH: $expected" else "TRIGGER MISMATCH: expected $expected, received $simulatedTrigger"
                    if (!triggerMatched) return SimulationResult(false, trace, state, "Simulated trigger did not match workflow trigger.")
                }
                step == "CHECK_NETWORK" -> trace += "SIMULATED READ: networkAvailable=${state.networkAvailable}"
                step == "CHECK_BATTERY" -> trace += "SIMULATED READ: battery=${state.batteryPercent}%; charging=${state.charging}"
                step == "CHECK" -> trace += "SIMULATED READ: state inspected; no mutation."
                step == "RECORD_EVENT" -> {
                    state = state.copy(simulatedRecords = state.simulatedRecords + 1)
                    trace += "SIMULATED WRITE: local sandbox record #${state.simulatedRecords}"
                }
                step == "LABEL_RESULT" -> trace += "SIMULATED LABEL: candidate reviewed."
                step == "WAIT" -> trace += "SIMULATED WAIT: time is not advanced in this deterministic run."
                step == "END" -> {
                    ended = true
                    trace += "SIMULATION END"
                    break
                }
            }
        }

        val completed = triggerMatched && ended
        return SimulationResult(
            completed = completed,
            trace = trace,
            finalState = state,
            blockedReason = if (completed) null else "Workflow did not reach a valid END after a matching trigger."
        )
    }
}
