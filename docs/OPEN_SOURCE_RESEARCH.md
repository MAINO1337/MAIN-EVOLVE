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
- Useful engineering patterns: cooldowns, bounded trigger-loop detection, event debouncing, routine indexing, explicit state snapshots for reversible operations, and separation of conditions from action execution.
- Integration: EVOLVE now has an independently implemented, platform-neutral WorkflowExecutionGuard with injected timestamps, cooldown checks, bounded loop history and unit tests. This is not a copy of AutoMatrix's Android action executor. The guard is not wired to real-world execution because EVOLVE's workflow runtime remains sandbox-only.
- Compatibility warning: permission-sensitive accessibility, notification, settings and device-control components are not imported wholesale. Each future action adapter must be individually permission-gated and reviewed.

### automate-flo

- Project: https://github.com/stevendejongnl/automate-flo
- Research finding: reverse-engineered reader/writer for LlamaLab Automate .flo files. Its README describes a binary envelope with big-endian magic/version, signed and unsigned LEB128 varints, object references/back-references, and per-block serializers. The project reports 90 of 423 block types supported and fixture-based import validation against a real Automate installation.
- Licence status: no repository licence was declared in GitHub repository metadata at review time. EVOLVE therefore does not copy or vendor its source code.
- Integration decision: use its public format research as a lead for an independently implemented parser, then validate every supported block with real .flo fixtures and round-trip tests. Current EVOLVE support remains header recognition and opaque-byte preservation only. Do not claim full .flo compatibility.
- Important distinction: the .flo format is undocumented and reverse-engineered; parser self-consistency is not sufficient. Real Automate import acceptance is the strongest compatibility test.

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
