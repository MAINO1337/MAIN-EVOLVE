# MAINO EVOLVE Architecture

## Current development scope
The current development branch contains a native Android Compose shell, local Room storage for device events and workflow drafts, app-active network/power/display observation, repeated-event and sequence learning, safe opportunity suggestions, workflow safety classification, deterministic virtual simulation, and a genome mutation/crossover foundation.

## Observation
- Network state is observed through ConnectivityManager callbacks.
- Battery, external-power, and screen on/off signals are collected through dynamic system receivers.
- Collection is user-toggleable and is stopped when the Activity leaves the foreground.
- Event history is local, capped at 5,000 records, and pruned to a 30-day retention window.
- No location, contacts, messages, call logs, microphone/camera input, notification contents, or other apps' private data are read.

## Local intelligence
The current learning layer is deterministic and offline. It groups recurring event types, detects repeated adjacent event transitions, and generates draft opportunities from a strict trigger allow-list. The displayed score is a heuristic repeat score, not a calibrated probability and not an on-device language model.

## Experimentation
- Workflow drafts are stored in Room and can be deleted.
- WorkflowSafetyGate allows only known local checks and local record operations.
- SandboxSimulator replays a draft against immutable in-memory state.
- Simulation does not call Android services, change device settings, launch apps, send messages, access the network, or write to the real event database.
- The current app has no real-world workflow executor.

## Evolution pipeline
Observe -> normalise -> persist -> discover recurring patterns -> propose safe draft -> validate -> virtual replay -> score -> mutate/crossover candidate -> request approval before any future real-world action.

## Outstanding development before release
- Dedicated observation/settings screen and data deletion controls.
- Better sequence mining, context-aware candidate generation, and fitness evaluation.
- Genome population persistence and repeatable evolution runs.
- Explicit approval/permission firewall and execution audit model.
- Optional, user-visible background observation with Android-compliant foreground-service controls.
- Accessibility and device compatibility testing on the HONOR GFY-LX2 / Android 14.
- Full UI instrumentation and regression coverage.
- Performance, battery, storage, and lifecycle tests.
