# Open-source engineering research and integration policy

Research snapshot: 2026-12-11.

A public repository is not automatically safe to copy. Before source reuse, check its licence, provenance, maintenance, Android/API compatibility, security model, and whether its assumptions match EVOLVE's local-first and explicit-approval design.

## Reviewed foundations

### Shizuku and Shizuku-API

- Project: https://github.com/RikkaApps/Shizuku
- API and developer guide: https://github.com/RikkaApps/Shizuku-API
- Shizuku project code is Apache-2.0; Shizuku-API repository is MIT.
- Relevant foundation: official binder lifecycle, permission request, UserService binding and unbinding patterns.
- Verified constraints: ADB-backed Shizuku is not root; available operations depend on Android version and shell privileges. UserService runs outside a normal app process; many Context APIs do not work there. A UserService must implement its own destroy/cleanup path.
- EVOLVE status: existing Shizuku API dependency is retained. UserService migration is a separate future task; do not replace the current Rish path until binder lifecycle, service death, cleanup, ProGuard/R8, Android 14 and device tests are covered.

### NexFlow and KotlinFlow

- NexFlow: https://github.com/ADSFAaron/NexFlow — Apache-2.0. Its pure-Kotlin flow model, schema validator, interpreter, MacroDroid parser/converter, run scheduler and UI node-driver foundations are vendored under `app/src/main/java/com/nexflow/` and adapted behind MAINO-owned interfaces. Imported flows remain disabled and unsupported source actions are opaque.
- KotlinFlow: https://github.com/joaonart/KotlinFlow — MIT. Used as the Compose graph canvas; `KotlinFlowGraphAdapter` translates to and from MAINO's canonical `AutomationFlow` and does not persist library models.
- Shizuku-API: https://github.com/RikkaApps/Shizuku-API — MIT. Used for binder and provider integration. Shizuku's separate manager app is not bundled.
- Preserve the upstream LICENSE and NOTICE texts under `licenses/`; see `THIRD_PARTY_NOTICES.md`.

### AutoMatrix

- Project: https://github.com/Shishir-ip/AutoMatrix
- Licence: MIT (verified in repository metadata and LICENSE).
- Reviewed source areas: automation engine, conflict manager, state-restoration manager, event receivers and scheduler.
- Useful engineering patterns: cooldowns, bounded trigger-loop detection, event debouncing, routine indexing, explicit state snapshots for reversible operations, and separation of conditions from action execution.
- Integration: EVOLVE now has an independently implemented, platform-neutral WorkflowExecutionGuard with injected timestamps, cooldown checks, bounded loop history and unit tests. This is not a copy of AutoMatrix's Android action executor. The guard is not wired to real-world execution because EVOLVE's workflow runtime remains sandbox-only.
- Compatibility warning: permission-sensitive accessibility, notification, settings and device-control components are not imported wholesale. Each future action adapter must be individually permission-gated and reviewed.

### OpenTasker

- Project: https://github.com/SysAdminDoc/OpenTasker
- Licence: MIT, according to the repository's published project metadata and licence references.
- Reviewed public project documentation and changelog: a mature local-first automation engine with preview/simulation/review gates, permission admission, cooldown and collision handling, event-source health diagnostics, structured run logs, bounded retries, import review, and WorkManager-backed restoration of temporary state.
- Integration decision: architectural reference only in this batch. The repository's current toolchain and feature surface are substantially larger and newer than EVOLVE's Android 14 / compileSdk 35 baseline. No unreviewed engine or action-executor code was copied. A later focused port must isolate pure Kotlin components, preserve MIT notices, and add EVOLVE-specific tests.
- Particularly valuable future patterns: explicit admission decisions, cause-linked execution IDs, observable health states (Loading/Ready/Stale/Error), state restoration journals, retry only for explicitly idempotent operations, and fail-closed permission gates.

### Easer

- Project: https://github.com/renyuneyun/Easer
- Licence: GPL-3.0-or-later.
- Relevance: event/condition/action automation model and plugin extension architecture.
- Integration decision: reference only. Its copyleft licence and older Android/Java implementation make wholesale code import inappropriate for this project without a deliberate licensing decision. Prefer to reproduce compatible concepts independently.

### automate-flo

- Project: https://github.com/stevendejongnl/automate-flo
- Research finding: reverse-engineered reader/writer for LlamaLab Automate .flo files. Its README describes a binary envelope with big-endian magic/version, signed and unsigned LEB128 varints, object references/back-references, and per-block serializers. The project reports 90 of 423 block types supported and fixture-based import validation against a real Automate installation.
- Licence status: no repository licence was declared in GitHub repository metadata at review time. EVOLVE therefore does not copy or vendor its source code.
- Integration decision: use its public format research as a lead for an independently implemented parser, then validate every supported block with real .flo fixtures and round-trip tests. Current EVOLVE support remains header recognition and opaque-byte preservation only. Do not claim full .flo compatibility.
- Important distinction: the .flo format is undocumented and reverse-engineered; parser self-consistency is not sufficient. Real Automate import acceptance is the strongest compatibility test.

### Android UsageStats and Accessibility policy

- UsageStats API: https://developer.android.com/reference/android/app/usage/UsageStatsManager
- Google Play AccessibilityService policy: https://support.google.com/googleplay/android-developer/answer/10964491
- UsageStats provides app-usage history/events but requires the user to grant Usage Access through Android Settings. This is a suitable optional source for coarse foreground-app context if the user explicitly enables it and the data remains local.
- Google Play policy restricts general automation apps from using AccessibilityService to autonomously initiate, plan and execute actions. Deterministic user-authored scripts are treated differently. EVOLVE's learning engine must therefore generate reviewable suggestions, not autonomously decide and carry out UI actions. Accessibility must not be treated as a general-purpose invisible observation channel.
- Integration decision: Usage Access remains a future opt-in observer; AccessibilityService is not adopted as the default engine.

### Android WorkManager

- Official documentation: https://developer.android.com/topic/libraries/architecture/workmanager
- Purpose: deferrable, constraint-aware persistent work. It is appropriate for bounded background analysis, cleanup, export and scheduled maintenance; it is not a replacement for an explicitly user-visible foreground service that must remain active while observing.
- Integration decision: use WorkManager for non-urgent durable jobs, not continuous observation or time-critical automation execution.

## Integration rules

1. Preserve copyright and licence notices for any copied or adapted MIT/Apache-2.0 code.
2. Do not copy code from repositories with no declared compatible licence.
3. Do not import a third-party action executor as a black box.
4. Keep imported flows inert until decoded, validated, permission-checked and explicitly approved.
5. Preserve unknown .flo blocks byte-for-byte; never silently drop unsupported nodes.
6. Keep all evolution and replay inside the sandbox until a separate deployment gate exists.
7. Test on the target HONOR GFY-LX2 Android 14 device; emulator success is not proof of OEM background reliability.


### Motion observation provenance

The pickup detector in `app/src/main/java/com/maino/evolve/observer/MotionPickupDetector.kt` adapts Cue's MIT-licensed sensor-trigger and pickup-detection approach, reimplemented for EVOLVE's bounded event lifecycle using Android `SensorManager`. No Cue runtime is vendored. The implementation uses a bounded proximity window and acceleration-magnitude change; no raw sensor stream is persisted. See `third_party/NOTICE` and `third_party/Cue-LICENSE`.
