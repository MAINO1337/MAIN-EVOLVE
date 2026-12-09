# MAINO EVOLVE

A local-first Android automation research laboratory that observes selected device signals, learns recurring event sequences, proposes workflow drafts, simulates them safely, and evolves sandbox-safe candidates.

## Project status

**Active development — not release-ready.** The current branch is an expanding prototype. APK packaging is intentionally disabled in the development CI workflow; only verification runs until development is complete.

## Implemented in the current branch

- Native Kotlin Android app with a Compose terminal-style dashboard.
- User-toggleable, foreground-only observation of network, battery, power-connection, and display state events.
- Local Room storage for observations, workflow drafts, and evolved genome populations.
- Event retention: maximum 5,000 records and 30-day expiry.
- Repeated-event and adjacent-sequence detection using deterministic offline algorithms.
- Safe opportunity generation from an explicit trigger allow-list.
- Persistent workflow drafts with deletion controls.
- Deterministic virtual simulation against in-memory state only.
- Fitness evaluation, mutation, crossover, and repeated population evolution with unsafe candidates rejected.
- Unit tests and Android emulator database tests in GitHub Actions.

## Not yet implemented

- Always-on background observation with a compliant foreground-service notification.
- A real Android automation executor or accessibility-based actions.
- Per-action permission and approval screens for real-world execution.
- Advanced context-aware learning or a bundled on-device language model. Current intelligence is lightweight, deterministic, and offline.
- Full device testing on the HONOR GFY-LX2 / Android 14.
- Final performance, battery, accessibility, and lifecycle validation.

## Safety model

- Core observation and analysis remain local; no cloud sync or analytics is configured.
- Observation stops when the app leaves the foreground and can be paused from the dashboard.
- The simulator has no Android service or device-action interface.
- Unknown and externally affecting workflow operations are blocked.
- No generated workflow can grant itself permissions.
- Real-world execution is not present in the current app.

## Development verification

GitHub Actions runs JVM unit tests, Android emulator instrumentation tests, and Android lint. APK packaging is deliberately deferred until the application and its tests are complete.

## Build environment

Open this repository in Android Studio with Android SDK 35 installed. The project uses Gradle Kotlin DSL and Java 17.
