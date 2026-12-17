# MAINO EVOLVE

A local-first Android automation research and creation environment.

## Current development status

**Active development — not release-ready.** Release builds remain blocked until feature development and verification are complete. CI assembles a debug APK only after unit tests, emulator tests, and lint pass.

## Implemented

- Kotlin Android application with a Compose terminal-style dashboard.
- Local Room database for device observations, workflow drafts, and genome populations.
- User-toggleable foreground observation of network, battery, power, and display signals.
- Offline event-pattern and sequence detection.
- Safe opportunity generation and workflow draft storage.
- Sandbox-only workflow simulation and safe genome mutation/crossover.
- Automation Studio with a native typed flow graph, block palette, editable parameters, sequential connectors, saved-flow selection, structural validation, and JSON import/export.
- MacroDroid-inspired trigger/action/constraint builder model and MAINO macro-interchange JSON adapter.
- Partial LlamaLab Automate `.flo` decoder for verified block layouts, decision branches, primitive expressions and selected actions. Decoded and opaque imports retain the exact original binary payload for lossless source export; unsupported block/expression layouts are not guessed.
- Android action providers for app/activity intents (including JSON categories and typed extras), HTTP(S) links, dialer, share sheet, notifications, toast, media volume, vibration, screen brightness (with user-granted Write Settings), accessibility actions and Shizuku-backed diagnostics.
- WorkManager one-shot, repeating-interval and daily local-time scheduling; event routing from opted-in observation for Wi-Fi transitions, battery, power, screen and package-level foreground events. Explicit opt-in observation is restored after reboot when Android permits the foreground-service start.
- Shizuku provider integration, permission-state reporting, a read-only allow-listed diagnostic terminal, and an optional Rish script/DEX install path with bounded command execution and per-command confirmation.

## Important compatibility boundaries

- This is not a full reimplementation of LlamaLab Automate's hundreds of block types. Current `.flo` support decodes a verified subset (including selected decisions/actions and ActivityStart with primitive fields) and retains the exact original bytes. Complex expressions, non-empty ActivityStart categories/extras/options, arrays/dictionaries and most other blocks still fall back to opaque preservation; they are not executed.
- MacroDroid-style triggers/actions/constraints are available in EVOLVE's native editor. The proprietary/encrypted MacroDroid full-backup format is not yet imported or exported.
- The Shizuku terminal requires Shizuku to be installed, running, and explicitly authorised. ADB-level Shizuku access is not root. EVOLVE cannot grant itself system privileges.
- Rish script and DEX files can be installed into app-private storage. The current checks validate basic file structure, not cryptographic authenticity; use files obtained from a trusted official Shizuku distribution. Rish commands require individual confirmation and are not restricted to the diagnostic allow-list.
- The Rish process bridge has a 15-second timeout and a 12,000-character output cap. UserService migration and device-specific compatibility verification remain outstanding.
- The native runtime and Android action providers are implemented, but the WorkManager execution worker is currently fail-closed: it records a blocked execution and does not dispatch Android actions. Live execution must remain disabled until a persisted approval/revocation model, permission checks, execution audit, cancellation and recovery tests are integrated. Imported Automate blocks that remain opaque cannot execute; unsupported Android operations report a blocked result rather than claiming success.

## Safety and privacy

- Observation is off by default and requires an explicit in-app opt-in. Observation data and workflows are stored locally. The foreground service displays an ongoing notification with a Stop action; Android 13+ notification access is requested once.
- The current observer set records network, battery, power and display state only; it does not capture screen contents, keystrokes or message contents.
- Android/OEM process management, force-stop and battery controls can still interrupt observation. HONOR GFY-LX2 validation remains outstanding.
- The Android 14 `specialUse` foreground-service declaration is documented in the manifest. Google Play distribution requires review and acceptance of the declared use case.
- No cloud sync or analytics are configured.
- Unknown workflow blocks remain opaque and cannot execute.
- The read-only diagnostic terminal uses a strict allow-list. The separate Rish command path accepts user-entered commands only after per-command confirmation; it is not restricted to that diagnostic allow-list and can have side effects.
- No workflow can grant itself Android permissions or Shizuku access.
- Background workflow dispatch is explicitly blocked until the user-approval repository is connected to the worker and the live-execution release gate is deliberately enabled. Scheduling and event matching are not evidence of approval.

## Verification

GitHub Actions runs JVM unit tests, Android emulator instrumentation tests, and Android lint. The emulator job uses software CPU emulation when hardware acceleration is unavailable. A debug APK artifact is assembled and uploaded only if all verification jobs pass; this is not a signed release build.

See [Automation Studio technical notes](docs/AUTOMATION_STUDIO.md), [architecture](docs/ARCHITECTURE.md), and [open-source research and integration policy](docs/OPEN_SOURCE_RESEARCH.md).


## Automate .flo compatibility

See [docs/FLO_REVERSE_ENGINEERING.md](docs/FLO_REVERSE_ENGINEERING.md) for the independently implemented binary parser, expression engine, block coverage, known gaps and fixture verification protocol.
