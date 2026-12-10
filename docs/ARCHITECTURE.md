# MAINO EVOLVE Architecture

## Product architecture: Autonomous AI Control

MAINO EVOLVE is organised around an autonomous learning and control loop, not around manual flow authoring:

1. **Observation layer:** collects permitted interaction and device-context signals through Android APIs and user-enabled accessibility capabilities.
2. **Event normalisation:** converts source callbacks into typed, timestamped local events with source, scope, and retention metadata.
3. **Habit intelligence:** correlates event sequences and context, detects recurring patterns, estimates recurrence, and maintains uncertainty.
4. **Opportunity engine:** ranks candidate automations and preserves the observed evidence separately from inferred purpose and trigger hypotheses.
5. **Proposal compiler:** maps only understood steps to supported typed trigger/condition/action nodes and leaves unknown steps unresolved.
6. **Approval and capability gate:** records user approval, permission scope, and proposal version before activation.
7. **Execution runtime:** subscribes to triggers, evaluates conditions, invokes declared action adapters, persists state, and records outcomes.
8. **Adaptation loop:** evaluates outcomes and user feedback, then proposes changes for review.

Manual Automation Studio, MacroDroid-style native flow creation, LlamaLab Automate compatibility, and Shizuku/Rish are supporting interfaces and execution/import capabilities.

## Current components
- Compose dashboard and Automation Studio.
- Room-backed observation, workflow, and genome repositories.
- App-active network, battery, power, and display observers.
- Accessibility-based structural UI observation and optional passive recurrence capture.
- Offline pattern detection, opportunity generation, and workflow draft storage.
- Typed AutomationFlow graph with block IDs, connectors, variables, constraints, and source-format metadata.
- JSON codec and legacy line-list migration.
- MacroDroid-inspired trigger/action/constraint interchange adapter.
- Automate .flo binary signature/header recognition and opaque-source preservation.
- Shizuku permission-state bridge and allow-listed diagnostic process runner.
- Virtual-only AutomationFlowSimulator.

## Current implementation boundaries
- The event observers are not yet a unified persistent autonomous background service.
- Passive accessibility matching is a limited recurrence signal; it is not a complete multi-signal habit model.
- Opportunity generation exists as a foundation, but proactive ranking and a complete opportunity inbox are not yet implemented.
- The simulator traverses virtual graph state only. It does not invoke Android services, launch apps, send messages, make HTTP requests, or execute shell commands.
- No approved live automation execution runtime or persistent trigger scheduler is complete.

## Flow execution safety
The simulator starts from a trigger, traverses graph connectors, evaluates supported virtual conditions, applies variable/log changes only to an in-memory state, and enforces a step budget. External action nodes stop simulation with an explicit blocked reason.

Any future runtime must be separate from learning and proposal generation. It requires versioned definitions, typed trigger subscriptions, permission-aware action adapters, timeouts, cancellation, duplicate suppression, audit logs, global pause, and per-automation disable/revoke. Unknown blocks, missing variables, missing permissions, and stale approvals must fail closed.

## Import/export
MAINO native flows use versioned JSON. Legacy line-based workflow drafts are migrated into native nodes when opened.
MacroDroid-inspired interchange JSON maps a trigger, action array, and constraint array to the same graph. It is not the MacroDroid proprietary encrypted full-backup format.
LlamaLab .flo uses a binary object graph with versioned block serialization and object back-references. The current reader validates the file signature and header, then preserves original bytes as an opaque attachment. Full block decoding requires a per-block registry and real Automate import validation; unsupported blocks must not be dropped or guessed.

## Shizuku and terminal
The app declares the Shizuku provider and checks binder availability and permission state. The diagnostic terminal requests Shizuku permission only after a user action. Commands are passed through an exact allow-list; no raw shell scripting, pipelines, redirects, or command chaining are accepted. Current process bridge uses Shizuku's process API as a compatibility step; migration to UserService and Rish support remain future work. Shizuku ADB privilege is not root and cannot access arbitrary app-private data.

## Outstanding work before release
- Unified, lifecycle-safe observation service with clear user-visible background status and Android-compliant foreground-service handling.
- Multi-signal habit clustering, temporal/context inference, confidence calibration, and false-positive suppression.
- Proactive Automation Opportunities inbox with evidence, explanations, user feedback, and ranked suggestions.
- Proposal compiler that maps observed habits to supported workflows and preserves unknown steps.
- Approval/capability gate and versioned automation definitions.
- Real action adapters, persistent trigger scheduler, execution state machine, audit history, cancellation, retries, and recovery.
- Outcome learning and safe proposal adaptation.
- Complete Automate .flo reader/writer with verified block registry and real-app fixture tests.
- MacroDroid native backup compatibility, subject to documented format and licensing constraints.
- Interactive Rish setup/import and Shizuku UserService integration.
- Full drag/drop canvas, branch editor, loop builder, and runtime scheduling.
- Full device compatibility testing on HONOR GFY-LX2 / Android 14, battery and lifecycle tests, accessibility and performance profiling.
- Expand unit, instrumentation, import round-trip, and real-device tests.
- Release signing, packaging, and APK generation only after feature freeze and passing verification.

See docs/AUTONOMOUS_AI_CONTROL.md for product definition, required behaviour, privacy rules, and release gates.