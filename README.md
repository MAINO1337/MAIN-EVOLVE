# MAINO EVOLVE

A local-first Android automation research and creation environment.

## Current development status

**Active development — not release-ready.** APK packaging remains deliberately disabled until feature development and verification are complete.

## Implemented

- Kotlin Android application with a Compose terminal-style dashboard.
- Local Room database for device observations, workflow drafts, and genome populations.
- User-toggleable foreground observation of network, battery, power, and display signals.
- Offline event-pattern and sequence detection.
- Safe opportunity generation and workflow draft storage.
- Sandbox-only workflow simulation and safe genome mutation/crossover.
- Automation Studio with a native typed flow graph, block palette, editable parameters, sequential connectors, saved-flow selection, structural validation, and JSON import/export.
- MacroDroid-inspired trigger/action/constraint builder model and MAINO macro-interchange JSON adapter.
- Initial LlamaLab Automate .flo signature/header reader. Valid .flo files can be retained as opaque source attachments; full block graph decoding and round-trip writing are not yet implemented.
- Shizuku provider integration, permission-state reporting, and a guarded diagnostic shell terminal. Commands in the diagnostic panel are limited to an explicit read-only allow-list. Imported Rish commands have a 30-second timeout and a bounded 12,000-character output buffer.

## Important compatibility boundaries

- This is not a full reimplementation of LlamaLab Automate's hundreds of block types. Current .flo support recognises the binary envelope and preserves the original bytes; it does not yet decode or execute imported Automate blocks.
- MacroDroid-style triggers/actions/constraints are available in EVOLVE's native editor. The proprietary/encrypted MacroDroid full-backup format is not yet imported or exported.
- The Shizuku terminal requires Shizuku to be installed, running, and explicitly authorised. ADB-level Shizuku access is not root. EVOLVE cannot grant itself system privileges.
- Rish executable installation and interactive Rish terminal compatibility are not yet implemented. Current terminal commands use the Shizuku API process bridge.
- Real-world workflow execution is not enabled. The simulator operates only on in-memory virtual state and rejects external side effects.

## Safety and privacy

- Observation data and workflows are stored locally.
- Observation stops when the app leaves the foreground or the user pauses it.
- No cloud sync or analytics are configured.
- Unknown workflow blocks remain opaque and cannot execute.
- Shell commands are allow-listed; shell operators and unapproved commands are rejected.
- No workflow can grant itself Android permissions or Shizuku access.

## Verification

GitHub Actions runs JVM unit tests, Android emulator instrumentation tests, and Android lint on Ubuntu 24.04 with software GPU emulation. Emulator infrastructure failures are tracked separately from application test failures. APK assembly is intentionally deferred.

See [Automation Studio technical notes](docs/AUTOMATION_STUDIO.md) and [architecture](docs/ARCHITECTURE.md).
