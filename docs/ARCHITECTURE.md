# MAINO EVOLVE Architecture

## Current development scope
The current branch contains a native Android Compose shell, local Room storage for device events, workflow drafts, and evolved genomes; app-active network/power/display observation; repeated-event and sequence learning; safe opportunity suggestions; workflow safety classification; deterministic virtual simulation; and a persisted genome mutation/crossover loop.

## Observation
- Network state is observed through ConnectivityManager callbacks.
- Battery, external-power, and screen on/off signals are collected through dynamic system receivers.
- Collection is user-toggleable and stops when the Activity leaves the foreground.
- Event history is local, capped at 5,000 records, and pruned to a 30-day retention window.
- No location, contacts, messages, call logs, microphone/camera input, notification contents, or other apps' private data are read.

## Local intelligence
The current learning layer is deterministic and offline. It groups recurring event types, detects repeated adjacent event transitions, and generates draft opportunities from a strict trigger allow-list. Displayed confidence and fitness values are heuristic scores, not calibrated probabilities and not an on-device language model.

## Experimentation
- Workflow drafts are stored in Room and can be deleted.
- WorkflowSafetyGate allows only known local checks and local record operations.
- SandboxSimulator replays a draft against immutable in-memory state.
- Simulation does not call Android services, change device settings, launch apps, send messages, access the network, or write to the real event database.
- The current app has no real-world workflow executor.

## Evolution
- Safe genome candidates are scored for structural completeness, allow-list compliance, redundancy, and complexity.
- Mutation and crossover produce next-generation candidates.
- Unsafe candidates are rejected; an invalid crossover falls back to a safe mutation.
- Genome populations are persisted locally and can be evolved repeatedly from prior generations.

## Evolution pipeline
Observe -> normalise -> persist -> discover recurring patterns -> propose safe draft -> validate -> virtual replay -> score -> mutate/crossover candidate -> persist population -> request approval before any future real-world action.

## Outstanding development before release
- Dedicated settings and diagnostics screens, plus data export controls.
- Better sequence mining, context-aware candidate generation, and outcome-based fitness evaluation.
- Genome population management and comparison UI.
- Explicit approval/permission firewall and execution audit model.
- Optional, user-visible background observation with Android-compliant foreground-service controls.
- Accessibility and device compatibility testing on the HONOR GFY-LX2 / Android 14.
- Full UI instrumentation and regression coverage.
- Performance, battery, storage, and lifecycle tests.
