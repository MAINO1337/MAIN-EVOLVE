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

### AutoMatrix

- Project: https://github.com/Shishir-ip/AutoMatrix
- Licence: MIT (verified in repository metadata and LICENSE).
- Reviewed source areas: automation engine, conflict manager, state-restoration manager, event receivers and scheduler.
- Useful engineering patterns: cooldowns, bounded trigger-loop detection, event debouncing, routine indexing, explicit state snapshots for reversible operations, and separation of conditions from action execution. Source review also found unsafe assumptions in its state-restoration implementation (for example, flashlight state is defaulted to false rather than captured, and several restore failures are swallowed). EVOLVE deliberately does not copy that restoration code.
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
- Research finding: reverse-engineered reader/writer for LlamaLab Automate .flo files. Its README describes a binary envelope with big-endian magic/version, signed and unsigned LEB128 varints, object references/back-references, and per-block serializers. The repository README and wiki currently disagree on block coverage (README reports 90 of 423; the wiki reports 123 of 423). Both describe fixture-based byte-round-trip tests and real Automate import verification. Treat the discrepancy as a documentation freshness issue and verify exact supported block fixtures before claiming compatibility.
- Licence status: no repository licence was declared in GitHub repository metadata at review time. EVOLVE therefore does not copy or vendor its source code.
- Integration decision: use its public format research as a lead for an independently implemented parser, then validate every supported block with real .flo fixtures and round-trip tests. Current EVOLVE support remains header recognition and opaque-byte preservation only. Do not claim full .flo compatibility.
- Important distinction: the .flo format is undocumented and reverse-engineered; parser self-consistency is not sufficient. Real Automate import acceptance is the strongest compatibility test.

### Android UsageStats and Accessibility policy

- UsageStats API: https://developer.android.com/reference/android/app/usage/UsageStatsManager
- Google Play AccessibilityService policy: https://support.google.com/googleplay/android-developer/answer/10964491
- UsageStats provides app-usage history/events but requires the user to grant Usage Access through Android Settings. EVOLVE now implements an optional observer for foreground-resume package names only, with a separate in-app toggle, deterministic event IDs, a 30-second polling interval and no activity-class/UI-content capture. This context can improve session grouping but does not establish user purpose.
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
