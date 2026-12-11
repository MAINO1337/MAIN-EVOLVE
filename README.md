# MAINO EVOLVE — Autonomous AI Control

**MAINO EVOLVE is an autonomous, habit-learning Android control system.** Its primary job is to observe recurring phone-use patterns, infer useful automation opportunities, explain those opportunities, and—after the user authorises a proposed automation—carry out the task automatically within approved permissions and limits.

It is not primarily a manual flow editor. The native flow builder, MacroDroid-style tools, LlamaLab Automate compatibility, and Shizuku/Rish controls are supporting capabilities of the autonomous intelligence system.

## Product loop
1. **Observe:** collect permitted device and interaction signals while the user has enabled observation.
2. **Learn:** correlate repeated app transitions, UI control events, network/power/battery context, time patterns, and outcomes. Separate facts from inferred intent.
3. **Discover:** identify recurring tasks without requiring the user to name them in advance.
4. **Propose:** generate a plain-language automation with evidence, confidence, trigger conditions, actions, permissions, and uncertainty.
5. **Authorise:** let the user inspect, edit, approve, reject, pause, or revoke. Sensitive actions require explicit capability authorisation.
6. **Execute:** run approved automations autonomously using supported Android APIs and permitted capabilities, with timeouts, cancellation, and audit records.
7. **Adapt:** evaluate outcomes, detect changed habits and failures, and recommend adjustments. Never silently expand permissions or scope.

The system should become more useful through observation and feedback; the user should not have to manually build every recurring task.

## Core product requirements
- Passive, opt-in observation with clear status, pause/resume, retention, and deletion.
- Local-first learning by default; no cloud upload of screen content or personal interaction history.
- Habit discovery from multiple weak signals, not a single repeated click sequence.
- Context-aware recurrence estimates with uncertainty and evidence.
- A continuously updated **Automation Opportunities** inbox.
- Human-readable proposals showing what, why, when, evidence, confidence, and required permissions.
- An approved automation runtime with trigger subscriptions, condition evaluation, action adapters, persistent scheduling, recovery, execution history, and kill switches.
- A safe experiment/sandbox system to compare candidate automations before activation.
- A native visual flow builder for advanced/manual automation.
- LlamaLab Automate .flo and MacroDroid-style compatibility, with unsupported formats clearly identified.
- Optional Shizuku/Rish integration; never claim root or silently grant privileges.

## Current development status

**Active development — not release-ready.** APK packaging remains deliberately disabled until feature development and verification are complete.

Implemented foundations:
- Kotlin Android application with Jetpack Compose dashboard.
- Local Room-backed event, workflow, and genome repositories.
- App-active network, battery, power, and display observation foundations.
- User-controlled AccessibilityService observation for structural UI events and optional passive recurrence capture.
- Offline event-pattern detection, opportunity generation, and workflow draft storage.
- Initial Automate This review/inference and passive sequence matching.
- Sandbox-only workflow simulation and safe genome mutation/crossover.
- Native typed Automation Studio graph, validation, JSON import/export, and MacroDroid-inspired model.
- LlamaLab Automate .flo signature/header recognition and opaque source-byte preservation.
- Shizuku permission-state reporting and guarded diagnostic command path.

## Important capability boundaries
- Autonomous habit learning is **not complete**. Current accessibility observation captures limited structural metadata and cannot reliably establish task purpose or understand all app content.
- Passive matching is a recurrence signal, not proof of intent or a reliable future schedule.
- Generated Automate This drafts remain review-only; they do not replay UI actions or execute tasks.
- The workflow simulator is virtual-only and does not perform real Android actions.
- .flo support recognises and preserves the binary envelope; full block graph decoding/writing is not implemented.
- MacroDroid-inspired workflows are not the proprietary encrypted MacroDroid backup format.
- Shizuku is not root and requires user installation, activation, and authorisation. EVOLVE cannot grant itself system privileges.
- Interactive Rish setup/runtime is not complete.

## Trust, privacy, and control

Autonomy does not mean uncontrolled access. Observation is visible and user-controlled. Data stays local by default. Typed text, passwords, clipboard contents, message bodies, and screenshots must not be collected as shortcuts to better inference. Every active automation must have inspectable scope, explicit permissions, pause/disable/revoke controls, and execution history. Unknown or unvalidated actions fail closed.

## Verification

GitHub Actions runs JVM unit tests, Android emulator instrumentation tests, and Android lint. Emulator infrastructure failures are tracked separately from application test failures. APK assembly is intentionally deferred.

See [Autonomous AI Control product specification](docs/AUTONOMOUS_AI_CONTROL.md), [architecture](docs/ARCHITECTURE.md), and [Automate This](docs/AUTOMATE_THIS.md).