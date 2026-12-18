# MAINO EVOLVE — Open-Source Foundations & Full Feature Development Programme

Status: engineering baseline and source-selection record
Branch: development/open-source-foundations
Base: 7b0b35f7a81cb302358bb950f9b2e9454c9843f1
Target device: HONOR GFY-LX2, Android 14
Current repository baseline: compileSdk 35, minSdk 29, targetSdk 35, Kotlin 2.0.21, Compose BOM 2024.12.01, Room 2.7.2, WorkManager 2.10.0, JDK 17, Shizuku API/provider 13.1.5.

## 1. Product definition (must not drift)

MAINO EVOLVE is an offline-first, autonomous automation-learning system, not merely a manual flow editor.

Its primary loop is:

1. User explicitly enables observation and chooses the categories of device activity that may be observed.
2. Local observers record minimal, timestamped events with source and permission provenance.
3. Pattern analysis detects repeated sequences, contexts and likely trigger timing.
4. The app produces an evidence-backed automation opportunity, including what it observed, why it thinks the task is repeatable, confidence, uncertainty and missing permissions.
5. User reviews and edits the proposed flow.
6. Flow is statically validated and simulated in a sandbox.
7. User explicitly approves the exact flow definition and its allowed capabilities.
8. Execution is admitted only when the approval fingerprint, capability grants, runtime state and Android permission state are still valid.
9. Every execution is logged; user can pause, cancel, revoke or delete the workflow and its observation data.

Manual creation, Automate .flo import, MacroDroid-style authoring and terminal access are complementary interfaces to this same workflow model. They must not replace the autonomous learning loop.

## 2. Source-selection policy

No source project is considered production-ready for integration merely because its README claims completeness. Before copying code or adding a dependency, record:
- repository and immutable commit/tag;
- SPDX license and notices for the exact files copied;
- last meaningful commit, release cadence, open security issues and CI status;
- min/target SDK, Kotlin, AGP, Compose and Gradle compatibility;
- transitive dependency and native binary footprint;
- unit/instrumentation coverage and device-specific risks;
- a small isolated proof-of-concept and rollback plan.

Prefer MIT/Apache-2.0 foundations where technically suitable. GPL-derived code must not be copied into the app unless the product's distribution/licensing obligations are deliberately accepted. Unknown or missing licenses mean no code reuse. Keep upstream attribution and a THIRD_PARTY_NOTICES inventory for every adopted component.

## 3. Open-source candidates investigated

### A. Automation engine and event/action patterns

**AutoMatrix — https://github.com/Shishir-ip/AutoMatrix**
- MIT application license; Kotlin, Compose, Room, DataStore.
- Inspected source tree includes AutomationEngine, ActionExecutor, ConditionEvaluator, ConflictManager, StateRestorationManager, event receivers, scheduler, permission manager/watchdog, notification listener, accessibility service and JVM tests.
- Good candidate for selective design/code comparison for event lifecycle, permission watchdog, state restoration and reliability tests.
- Not a drop-in engine: its routine model and current feature scope do not implement MAINO EVOLVE's autonomous habit inference, .flo graph semantics, capability fingerprinting or current execution admission architecture.
- Before any code transplant, pin a commit and audit each file/dependency. Preserve MAINO's domain model and adapter boundaries.

**Cue — https://github.com/Rujul-Rumale/Cue**
- MIT; modern Kotlin event-driven architecture.
- Inspected tree includes TriggerProvider, AutomationEngine, ActionExecutor, ConditionEvaluator, EnginePolicy, Android state readers, trigger providers for battery, Bluetooth, calendar, cell tower, location, motion, SMS, time, USB, and import/export.
- Useful reference for provider contracts, normalized trigger events and event-driven execution.
- Small repository history (six commits at research time); treat as a focused reference implementation, not a proven production platform. Independently validate every Android permission/API path.

**Easer — https://github.com/renyuneyun/Easer**
- GPL-3.0-or-later. Its event/condition/operation/plugin architecture is conceptually relevant.
- Upstream documentation explicitly warns that maintenance speed is affected by time constraints.
- Do not transplant GPL code into this codebase without an explicit licensing decision. Use public design concepts only; verify any independently reimplemented behaviour.

**Mahout — https://github.com/ankurCES/Mahout**
- Interesting broad architecture reference for node-based automation, AI tools, knowledge retrieval, MCP and accessibility actions.
- A repository-level LICENSE file was not found in the inspected default-branch tree. Therefore it is NOT approved for code reuse until a valid license covering the exact source is confirmed.
- The repository history is small. Treat its feature descriptions as a research lead, not evidence of production maturity.

### B. Visual graph editor

**KotlinFlow — https://github.com/joaonart/KotlinFlow**
- MIT; Jetpack Compose-native node canvas, pan/zoom, node dragging, typed handles, edge routing, minimap, auto-layout and JSON graph serialization.
- Includes tests for geometry, graph state, serialization and layout.
- Best current candidate for a bounded editor spike. Source inspection confirms upstream Kotlin 2.0.21, AGP 8.9.1, compileSdk 35, JDK 17 and Compose BOM 2024.12.01, matching MAINO's Kotlin/Compose/JDK/SDK baseline. MAINO's AGP is 8.7.3, so dependency resolution and build compatibility still require CI proof.
- Required spike: render the existing AutomationFlow model, preserve node IDs/ports/config, round-trip connections, maintain accessibility/touch usability on a 360dp-wide phone, and benchmark a 100-node graph.

**Google Blockly Android — https://github.com/google/blockly-android**
- Apache-2.0, but the Android repository's visible release/activity is older and its model is block-programming oriented rather than a direct fit for the existing typed AutomationFlow graph.
- Do not select as the primary editor unless a separate expression/block authoring need justifies it.

**Current MAINO graph editor**
- `AutomationGraphCanvas.kt` already implements a custom Compose canvas and consumes the canonical AutomationNode/AutomationConnection model.
- Do not replace it blindly. First create a visual/editor contract test suite and compare KotlinFlow against it. Keep a migration adapter so persisted workflows remain unchanged.

### C. Privileged Android integration

**Shizuku / Shizuku-API — https://github.com/RikkaApps/Shizuku and https://github.com/RikkaApps/Shizuku-API**
- Shizuku API source is MIT; Shizuku itself documents its own Apache-2.0 code license and branding restrictions.
- MAINO already declares Shizuku API/provider 13.1.5. Avoid adding a duplicate dependency.
- The API requires Shizuku/Sui to be installed and started by the user; non-root Android 11+ setup uses Wireless Debugging/ADB. MAINO cannot silently self-grant shell, signature, secure-settings or privileged permissions.
- Build a typed capability provider: binder state, permission state, supported command capabilities, Android version checks, explicit user authorization, timeout, cancellation, output limits, audit records and failure reasons.
- Never pass arbitrary UI strings directly to a shell. Use allowlisted command templates and strict argument validation. ADB/shell identity is not root identity.

### D. Local AI inference

**llama.cpp — https://github.com/ggml-org/llama.cpp**
- MIT; actively maintained C/C++ inference engine with Android build/binding documentation.
- Candidate for optional on-device language-model assistance for explaining patterns and drafting workflow JSON.
- The target HONOR device has limited memory headroom. No model should be bundled or loaded by default. First benchmark a small quantized model for peak RAM, load time, token latency, battery and thermal behaviour.
- Deterministic Kotlin logic remains authoritative for trigger detection, graph validation, safety, permission admission and execution. LLM output is untrusted draft data and must pass schema validation and user review.

### E. Existing first-party foundations (preferred over adding duplicate libraries)

- Room: workflow/event/genome/execution/approval persistence and migrations.
- WorkManager: durable deferred work and retry scheduling; exact alarms and event observers must be used only where platform semantics require them.
- Kotlin Coroutines/Flow: event streams and background analysis.
- Jetpack Compose: native screens and editor UI.
- Existing AutomateFloDecoder / AutomateExpressionEvaluator: retain original imported payload and unknown block data; add verified decoders incrementally.
- Existing MacroDroidStyleAdapter: compatibility mapping only; do not claim native MacroDroid import/export parity until verified fixtures prove it.
- Existing ShizukuTerminal/RishBridge: harden and test rather than introducing another shell library.

## 4. Full feature workstreams and acceptance criteria

### W1 — Core workflow model and runtime
- Single versioned graph schema; typed input/output ports; deterministic graph traversal; explicit branch/loop semantics; bounded loops, timeouts and cancellation.
- Separate pure Kotlin engine from Android platform adapters.
- Persist execution checkpoints so process death can resume or safely terminate without duplicate side effects.
- Add idempotency keys, per-action admission checks, action result types, retry policy and structured execution traces.
- Acceptance: deterministic JVM suite, property tests for graph invariants, cancellation/recovery tests, instrumented Room migration and duplicate-event tests.

### W2 — Visual Automation Studio
- Feature-complete node palette, graph canvas, edge/port validation, node inspector, search, grouping, minimap, undo/redo, copy/paste, zoom-to-fit, auto-layout, keyboard/accessibility and large-graph performance.
- Mobile-first compact layout for 360dp screens; do not require desktop-sized drag targets.
- Acceptance: editor round-trip preserves exact graph semantics and unknown imported nodes; Compose UI tests for create/edit/connect/delete/undo/save/reopen; benchmark 100+ nodes.

### W3 — Autonomous observation and Automate This
- Explicit opt-in foreground observation; visible persistent notification and immediate stop.
- Permission-aware event providers; event provenance, privacy filters, retention controls and deletion.
- Detect sequences, recurrence, context and likely trigger windows with confidence calibration and false-positive controls.
- Explain evidence in human-readable form; distinguish observed fact from inferred purpose.
- One-off captured task and recurring habit learning are different evidence classes.
- Acceptance: synthetic and anonymized event corpus; precision/recall and false-positive reports; battery/background limits; tests for pause/stop/revoke and data deletion.

### W4 — Triggers, conditions and Android actions
- Provider registry and capability catalog; API-level/device support matrix.
- Triggers for boot, time, battery/charging, network/Wi-Fi, Bluetooth, screen, foreground app, notifications, sensors, location and app state where permitted.
- Conditions evaluated against immutable runtime snapshots.
- Action adapters for intents, notifications, media/volume, settings deep links, accessibility, HTTP, files and Shizuku-backed operations where genuinely supported.
- Every action declares permissions, capability requirements, side-effect class, timeout and reversibility.
- Acceptance: contract tests per provider/action, Android 14 instrumentation, permission-denial tests and honest unsupported-capability reporting.

### W5 — .flo import/export and expression engine
- Treat .flo as a versioned binary format; never infer fields from one sample.
- Maintain a fixture corpus of real exported flows across Automate versions and block types.
- Preserve unknown blocks, extras, arrays, dictionaries, expression source, graph links and original bytes.
- Implement lossless decode/encode where possible; otherwise label import as partial and prevent unsafe execution.
- Expression engine needs typed values, arrays/dictionaries, nulls, numeric/string operations, boolean logic, escaping, evaluation budgets and deterministic errors.
- Acceptance: golden fixtures, round-trip byte equality where supported, semantic equality where canonicalized, fuzzing malformed inputs, and per-block coverage matrix.

### W6 — MacroDroid interoperability
- Build a documented adapter between MacroDroid concepts and the canonical graph schema.
- Import/export only documented or verified formats; do not reverse-engineer proprietary app internals in ways that violate terms.
- Mark unsupported triggers/actions and preserve source metadata.
- Acceptance: a test corpus for each supported mapping, round-trip and loss reporting.

### W7 — Shizuku terminal and privileged capability layer
- Permission centre distinguishes normal runtime permissions, special app access, Accessibility/Notification Listener, Shizuku ADB identity and root/Sui.
- Setup wizard uses the device's own Wireless Debugging flow and user-mediated pairing; cannot grant itself privileges.
- Command execution is typed, allowlisted, cancellable, bounded and fully audited.
- Acceptance: tests for binder loss, service restart, user revocation, malformed args, shell quoting, command timeout, output truncation and Android-version differences.

### W8 — Sandbox, approval and safety architecture
- Simulation must not call Android action adapters.
- Approval binds to immutable graph fingerprint and declared capability set.
- Revalidate before every side-effecting action; revocation stops later actions.
- Separate simulation, manual preview, dry-run, and live execution modes.
- Keep live execution disabled until all end-to-end permission, audit and instrumentation gates pass.
- Acceptance: negative tests for every bypass path, approval race, workflow mutation, deletion, revoked permission, process restart and worker retry.

### W9 — Local AI assistant and evolution engine
- AI proposes explanations, graph drafts and optimization candidates; deterministic validators decide whether they are structurally valid.
- Keep model optional and user-selectable. Provide no-model mode with full core functionality.
- Never let a model directly invoke shell, accessibility or Android actions.
- Acceptance: offline tests, prompt-injection fixtures, malformed JSON handling, resource benchmarks and reproducible draft validation.

### W10 — Terminal-style interface, logs and diagnostics
- Unified event timeline, execution trace, provider health, permission readiness, workflow diagnostics and exportable redacted logs.
- Terminal is a controlled diagnostic/command surface, not an unrestricted root console.
- Acceptance: secret redaction tests, bounded logs, crash-safe exports and accessibility contrast/font-size tests.

### W11 — Reliability, lifecycle and HONOR compatibility
- Reboot restoration, battery-optimization guidance, background restrictions, OEM startup controls and permission watchdog.
- No promise that an app can disable every OEM power restriction or force all permissions.
- Test foreground service type declarations and Android 14 restrictions.
- Acceptance: Android API 29–35 CI matrix where available; API 34 emulator instrumentation; real HONOR GFY-LX2 test checklist covering reboot, app standby, screen off, battery saver, permission revocation, Wi-Fi changes and process death.

### W12 — Release engineering
- Build reproducibility, dependency/license inventory, SBOM, signing, versioning, APK size and install/upgrade tests.
- All tests must pass; no skipped checks or test bypass.
- CI debug logging remains enabled where supported.
- Acceptance: complete CI, instrumentation, lint, static analysis, license review, target-device smoke test and signed APK verification.

## 5. Delivery order

1. Stabilize PR #6 persisted approval integration and finish API 34 instrumentation. Do not mix broad feature refactors into this branch.
2. Create feature branches from the verified integration baseline, with each branch owning one workstream and its tests.
3. First implementation tranche: W1 runtime contracts, W2 graph editor spike, W4 provider/action capability registry, W5 .flo fixture corpus, W7 Shizuku adapter tests.
4. Second tranche: W3 observation/learning quality, W6 MacroDroid mappings, W8 execution coordinator and audit.
5. Third tranche: W9 optional local AI, W10 diagnostics, W11 OEM compatibility.
6. Final tranche: W12 release verification and APK.

Each tranche is a real code change with unit/instrumentation tests, not a documentation-only completion. No workstream is marked complete until its acceptance criteria are met.

## 6. Immediate blockers and evidence gaps

- PR #6 remains open and stacked on the execution-admission branch; do not merge it until its current CI and API 34 instrumentation are green.
- Two API 34 instrumentation attempts are currently in progress on the same head commit; avoid creating more duplicate runs. Review their outcomes before changing workflow configuration.
- The original user-provided BingoNight! .flo fixture is not currently available in this project file search. Re-upload it to add it to the golden corpus.
- Existing graph canvas is a custom implementation. A KotlinFlow 1.0.1 integration spike is now on draft PR #7: https://github.com/MAINO1337/MAIN-EVOLVE/pull/7. It adds a one-way/two-way UI-model adapter and tests while retaining the canonical MAINO schema. CI has not yet passed, and the existing canvas remains in place.
- Shizuku dependency exists, but dependency presence is not proof that the complete privileged capability layer is implemented or tested.
- Local AI runtime is not integrated; target-device RAM/thermal benchmark is a prerequisite.
- MacroDroid adapter exists, but full compatibility is not established.
- No APK is approved or produced by this programme until all release gates pass.

## 7. Source links and license references

- AutoMatrix (MIT): https://github.com/Shishir-ip/AutoMatrix
- Cue (MIT): https://github.com/Rujul-Rumale/Cue
- Easer (GPL-3.0-or-later): https://github.com/renyuneyun/Easer
- Mahout (license not verified; no code reuse): https://github.com/ankurCES/Mahout
- KotlinFlow (MIT): https://github.com/joaonart/KotlinFlow
- Blockly Android (Apache-2.0): https://github.com/google/blockly-android
- Shizuku API (MIT): https://github.com/RikkaApps/Shizuku-API
- Shizuku (Apache-2.0 code; branding restrictions apply): https://github.com/RikkaApps/Shizuku
- llama.cpp (MIT): https://github.com/ggml-org/llama.cpp
- AndroidX WorkManager: https://developer.android.com/topic/libraries/architecture/workmanager
- Android foreground services: https://developer.android.com/develop/background-work/services/foreground-services
