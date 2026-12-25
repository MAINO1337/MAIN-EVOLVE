# MAINO EVOLVE

A local-first Android automation research and creation environment.

## Current development status

**Active development — not release-ready.** Release builds remain blocked until feature development and verification are complete. CI assembles a debug APK only after unit tests, emulator tests, and lint pass.

## Implemented

- Kotlin Android application with a Compose terminal-style dashboard.
- Local Room database for device observations, workflow drafts, and genome populations.
- User-toggleable foreground observation of network, battery, power, and display signals.
- Optional Android Usage Access observer for app foreground package context, separately enabled by the user and stored locally.
- Dashboard learning-evidence audit with validated app metadata counts, evidence window, and bounded top-package frequency summary.
- Offline event-pattern and sequence detection.
- Safe opportunity generation and workflow draft storage.
- Sandbox-only workflow simulation and safe genome mutation/crossover.
- Automation Studio with a native typed flow graph, block palette, editable parameters, sequential connectors, saved-flow selection, structural validation, and JSON import/export.
- MacroDroid-inspired trigger/action/constraint builder model and MAINO macro-interchange JSON adapter.
- LlamaLab Automate .flo v114 partial decoder with bounded object-graph parsing, back-reference handling, a small verified serializer registry, conservative conversion of supported blocks into native drafts, and preservation of original source bytes.
- Legacy-extension compatibility research: Automate Legacy is a separate LlamaLab add-on service for selected deprecated Android capabilities and its package-install workaround. It is not the Automate engine and is not a general-purpose SDK for third-party apps; EVOLVE will implement equivalent capabilities natively through its own permissioned Shizuku bridge rather than bundle or impersonate Automate.
- Shizuku UserService compatibility engine: native AIDL service executes explicit, allow-listed privileged operations without requiring manually installed Rish files. Initial capabilities include verified Wi-Fi enable/disable with `cmd wifi` then `svc wifi` fallback, Bluetooth enable/disable through `svc bluetooth`, read-only allow-listed settings, and bounded verified writes for selected display settings.
- Optional Shizuku capability bridge: the EVOLVE dashboard and local automation remain available without Shizuku. Wi-Fi, Bluetooth and privileged settings operations report `REQUIRES_SHIZUKU` until the service is running and this app is explicitly authorised. Binder lifecycle changes refresh capability state automatically. The integration includes a read-only allow-listed diagnostic terminal and a separately configured Rish script/DEX command bridge.

## Important compatibility boundaries

- This is not a full reimplementation of LlamaLab Automate. The current parser verifies format v114 and supports a limited set of object/block serializers. The native translator maps only selected block types; unmapped or unsupported content remains opaque. Original source bytes can be exported unchanged, but arbitrary edited native graphs cannot be written as general-purpose .flo files. Compatibility with all Automate versions and real-world flows is not established.
- MacroDroid-style triggers/actions/constraints are available in EVOLVE's native editor. The proprietary/encrypted MacroDroid full-backup format is not yet imported or exported.
- Shizuku is a required runtime dependency, not an optional feature. The app opens its main dashboard only when the Shizuku binder is live and permission is granted. ADB-level Shizuku access is not root. EVOLVE cannot grant itself system privileges.
- Rish script and DEX files can be installed into app-private storage. The current checks validate basic file structure, not cryptographic authenticity; use files obtained from a trusted official Shizuku distribution. Rish commands require individual confirmation and are not restricted to the diagnostic allow-list.
- The separate Rish terminal can install a script and DEX into app-private storage and run user-entered commands after per-command confirmation. It is independent of the native AIDL UserService compatibility engine. Rish execution has a 15-second timeout and a 12,000-character output cap; its file checks validate basic structure, not cryptographic authenticity.
- Real-world workflow execution is not enabled. The simulator operates only on in-memory virtual state and rejects external side effects.
- Device-control operations are an initial compatibility layer, not universal Android bypasses. Wi-Fi/Bluetooth command availability and verification output vary by Android release and OEM. Shell UID is not root; operations requiring root, system signing, device-owner status or user confirmation remain unavailable. Hardware verification is pending.

## Safety and privacy

- Observation is off by default and requires an explicit in-app opt-in. Observation data and workflows are stored locally. The foreground service displays an ongoing notification with a Stop action; Android 13+ notification access is requested once.
- The current observer set records network, battery, power and display state only; it does not capture screen contents, keystrokes or message contents.
- Android/OEM process management, force-stop and battery controls can still interrupt observation. HONOR GFY-LX2 validation remains outstanding.
- The Android 14 `specialUse` foreground-service declaration is documented in the manifest. Google Play distribution requires review and acceptance of the declared use case.
- No cloud sync or analytics are configured.
- Unknown workflow blocks remain opaque and cannot execute.
- The read-only diagnostic terminal uses a strict allow-list. The separate Rish command path accepts user-entered commands only after per-command confirmation; it is not restricted to that diagnostic allow-list and can have side effects.
- No workflow can grant itself Android permissions or Shizuku access.

## Verification

GitHub Actions runs JVM unit tests, Android emulator instrumentation tests, and Android lint. The emulator job uses software CPU emulation when hardware acceleration is unavailable. A debug APK artifact is assembled and uploaded only if all verification jobs pass; this is not a signed release build.

See [Automation Studio technical notes](docs/AUTOMATION_STUDIO.md), [architecture](docs/ARCHITECTURE.md), and [open-source research and integration policy](docs/OPEN_SOURCE_RESEARCH.md).


Learning intelligence also presents bounded recurrence trigger windows. They summarize historical timing variation for review; they are not schedules and never execute automations.


Automatically inferred opportunities now pass an evidence and sandbox-safety review before the dashboard enables saving them as drafts. Weak candidates request more observations; unsupported or side-effecting steps are blocked. Saving a draft never enables execution.
