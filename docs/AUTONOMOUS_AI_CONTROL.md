# MAINO EVOLVE — Autonomous AI Control

## Product definition

MAINO EVOLVE is an autonomous Android control system that discovers useful automations from the user's naturally recurring phone habits. It should not depend on the user knowing what can be automated, remembering to start a recording, or manually describing every task.

**Observe → correlate → infer → discover → propose → authorise → execute → evaluate → adapt.**

Manual flow creation is a secondary expert tool. It must not become the app's central interaction model.

## What autonomous means

- Observation can run in the background after the user explicitly enables relevant Android capabilities and sees a persistent, understandable status.
- The system independently discovers candidate tasks and recurring situations; it does not wait for the user to name them.
- It learns from repeated patterns and context across apps, time, network state, charging state, screen state, and other permitted signals.
- It estimates recurrence and trigger context rather than simply replaying a sequence of clicks.
- It creates useful automation proposals and presents them proactively.
- Once the user approves a proposal and its required capabilities, the runtime can perform the approved actions automatically when triggers and conditions occur.
- It monitors outcomes and proposes improvements when the user's behaviour changes.

Autonomous execution is scoped to previously approved automations. The system must never silently expand permissions, invent user intent, or take high-impact actions based only on a statistical guess.

## Observation model

### Signal categories
1. Device context: network availability/transport/validation, charging/power state, battery bands, screen/display state, time and app lifecycle.
2. Interaction structure: app package, screen transition, accessibility event type, UI class/resource identifier, and event timing where available.
3. Automation outcome: whether an approved workflow ran, completed, failed, timed out, or was cancelled.
4. User feedback: approve, edit, reject, snooze, pause, disable, and correction of inferred purpose.

### Privacy boundaries
- Local-first storage and processing by default.
- Do not capture passwords, typed field contents, clipboard, message bodies, private notification content, or screenshots for habit inference.
- Avoid collecting full notification text; use package/category/timing metadata unless a narrowly scoped feature is explicitly enabled.
- Observation is opt-in, visible, pausable, bounded by retention, and deletable.
- Accessibility permission is granted by the user in Android Settings; it is not silently enabled.
- Respect Android background-execution limits and foreground-service disclosure requirements.

### Evidence versus inference
Every candidate must preserve two separate records:
- Observed evidence: timestamped, permitted signals and event sequences.
- Inferences: task label, likely purpose, recurrence estimate, contextual trigger hypothesis, and confidence.

The UI must never present an inference as an observed fact. Low-confidence candidates remain suggestions for more observation, not executable workflows.

## Habit and opportunity discovery

Candidate evaluation should consider repeated interaction sequence similarity, app/screen transitions, time regularity, network/power/battery/screen context, interval stability, recency, user feedback, and whether a safe supported action mapping exists.

A repeated event sequence alone is insufficient. Candidate scoring should combine independent signals, penalise missing evidence, and expose why a score was assigned. Recurrence estimates should use robust statistics and show sample count and uncertainty.

## Automation Opportunities inbox

Every suggestion must explain what was noticed, the purpose hypothesis and confidence, evidence and repetition count, when it should run, what it will do, required access, failure risks/reversibility, and controls to approve, edit, reject, snooze, pause, disable, or revoke.

Rank suggestions by usefulness, recurrence strength, confidence, time saved, and execution risk—not frequency alone.

## Safe autonomous runtime

The runtime is separate from the learner and proposal generator. Required components:
1. Persistent automation repository and versioned definitions.
2. Trigger/event subscriptions with lifecycle-safe registration.
3. Condition evaluator with typed variables and bounded expressions.
4. Action adapter registry declaring required permissions, side effects, timeout, cancellation, and reversibility.
5. Scheduler for time/context triggers, with reboot and process-death recovery where Android permits.
6. Execution state machine: queued, eligible, running, succeeded, failed, timed out, cancelled, blocked.
7. Per-run audit trail and diagnostics.
8. Duplicate suppression, rate limits, retry policy, and loop prevention.
9. Global pause/kill switch and per-automation disable/revoke controls.
10. Explicit approval gates for sensitive actions and any scope change.

The runtime must fail closed on unknown blocks, missing variables, missing permissions, stale proposals, or unsupported Android behaviour. A failed action must not be reported as successful.

## Learning and adaptation

Record only minimum outcome metadata needed to evaluate reliability. Detect repeated success/failure, user intervention, user feedback, and changed app structure/context. Adaptation may recommend a changed trigger, condition, or action, but must not silently add actions or broaden permissions. Material changes require review.

## Experiment laboratory

Generate competing candidate automations for discovered habits and test them against recorded metadata in a local sandbox. Score trigger precision, missed opportunities, false positives, completion reliability, user effort saved, permission footprint, and side-effect/recovery risk. Mutation/crossover must operate on validated workflow structures, never arbitrary executable code. Sandbox scores are estimates, not proof of real-device safety.

## Product surfaces

- Autonomous Control dashboard: observation state, learning health, opportunities, active automations, recent outcomes, global pause.
- Automation Opportunities: proactive proposals and evidence.
- Active Automations: enabled workflows, scope, expected trigger, reliability, permissions, controls.
- Activity & Learning: what was observed, inferred, and why a proposal appeared.
- Automation Studio: advanced visual/manual flow authoring and debugging.
- Compatibility Center: native flow import/export, LlamaLab Automate .flo status, MacroDroid-style interchange status.
- Device Access: accessibility, notification, Shizuku, battery-optimisation, and background capability diagnostics.

## Development sequence and release gates

### Phase A — Autonomous discovery foundation
- Unified event model and local event store.
- Background-safe, user-visible observation lifecycle.
- Cross-signal correlation and recurrence analysis.
- Evidence/inference separation.
- Opportunity ranking and explanation.
- Tests for false positives, retention, and lifecycle behaviour.

### Phase B — Proposals and review
- Opportunity inbox and user feedback.
- Candidate workflow synthesis from observed patterns.
- Supported-action mapping and explicit unknown-step handling.
- Editable trigger/condition/action proposals.
- Permission preview and approval records.

### Phase C — Controlled execution
- Runtime state machine and scheduler.
- First-party Android action adapters.
- Permission and capability checks.
- Persistent execution history, cancellation, retry, recovery.
- Device-level tests on supported Android versions.

### Phase D — Adaptation and experiment lab
- Outcome learning and automation reliability scoring.
- Candidate comparison and safe mutation.
- Change detection and review-based adaptation.

### Phase E — Advanced integrations
- Full visual flow builder.
- Shizuku UserService/Rish path with strict command scope.
- Verified LlamaLab Automate .flo decoding and round-trip writer.
- Expanded MacroDroid interoperability where technically and legally supported.

No phase is complete solely because UI or data models exist. Each capability requires tests and a clear distinction between simulated, proposed, approved, and live execution.