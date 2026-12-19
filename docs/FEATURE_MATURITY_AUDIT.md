# MAINO EVOLVE — Feature Maturity Audit and Parallel Repair Backlog

Audit baseline: branch `development/native-capability-registry`, source commit `1333547d4daf4d70326a8ef60eec976e27ae26ad`; branch verification passed on this commit (run #936). This remains a source/CI audit, not target-device acceptance.

This is an evidence-based source audit, not a claim of runtime verification. Status labels:
- **Implemented / source-present**: code exists; runtime behavior still requires the listed tests.
- **Partial**: only a limited subset of the requested capability exists.
- **Missing**: no implementation found in the audited source tree.
- **Device verification required**: emulator/unit tests cannot establish OEM/device behavior.

## Executive findings

The app is explicitly documented as **not release-ready**. The main architecture has useful foundations (Room persistence, offline pattern analysis, native flow graph, sandbox simulator, Shizuku bridge), but several headline capabilities remain partial. The .flo decoder now translates a verified subset of version 114 blocks into native nodes and preserves the original payload; unsupported block layouts remain outside the decoder's supported subset. Observation still sees a narrow set of system signals, and the editor/runtime do not yet provide full LlamaLab Automate parity.

## Feature-by-feature maturity

| Feature | Current evidence | Status | Required development / acceptance evidence |
|---|---|---|---|
| Autonomous habit observation | User-controlled foreground service records network, battery/power, display and optional UsageStatsManager app foreground/background transitions. Usage Access is separately granted in Android Settings; package identifiers and timestamps only. | Partial | Add HONOR background/battery validation, longer-term session continuity, data minimisation controls and retention tests. No screen/keystroke/notification/message capture. |
| Event-to-workflow routing | WorkManager queue with explicit allow-listed event types, current persisted approval revalidation, and trigger matching for Wi-Fi, battery, power, screen, app foreground and notification metadata. Filters use the Android observer's actual `plugged` field; unsupported `charging` filters now fail closed. Attributes are bounded and duplicate-key input is rejected. | Partial | Add route-to-worker instrumentation, retry/idempotency tests, event freshness policy, and HONOR background-delivery verification. |
| “Automate This” learning | Explicit task-capture switch records start/stop markers. The learner isolates the latest capture while continuing background habit analysis, analyzes a single captured sequence as a low-confidence candidate, suggests the most-observed app package, and infers conservative local-time hints from repeated timestamps. User confirmation saves purpose, preferred timing and evidence as inert flow metadata. Recurrence analysis now requires three distinct local calendar days, not merely three sessions clustered on one day. | Partial | Improve package-to-human-label mapping, confidence calibration and review/rejection history; test longer real-device observation sessions. Timing hints are descriptive only, not a scheduler. |
| Smart automation suggestions | Opportunity engine converts patterns to draft ideas, rejects non-finite/out-of-range confidence values, and now limits candidates to event types with a real router path. Generic network/background event patterns are not labelled executable when no matching trigger exists. | Partial | Persist evidence/provenance; useful natural-language explanation; threshold calibration; review UI and end-to-end persistence tests. |
| Native automation model / codec | Typed flow model, JSON codec, validator and unit tests exist. | Implemented / source-present | Fuzz malformed input, schema/version migration, round-trip unknown-node preservation, large-flow performance. |
| Workflow fiber execution | Graph runtime now routes Subroutine, Fork and Fiber Stop flows through a deterministic round-robin scheduler with isolated variable snapshots, subroutine return-variable copying, parent/child URI variables, attached/detached fork lifecycle and bounded shared step execution. | Partial | Expand parity for additional Automate fiber edge cases, persistent execution/recovery, cancellation races, and real imported .flo fixtures; verify all supported branches and device-side effects remain gated. |
| Visual flow builder | Compose editor includes draggable nodes, rendered connectors, direct output-port-to-target connections, persisted node positions, pinch zoom and canvas pan, alongside the block inspector. | Partial | Add drag-from-palette node creation, richer branch/loop affordances, larger accessible hit targets, and rotation/state restoration tests on the HONOR device. |
| LlamaLab Automate .flo import | Independent bounded decoder handles a verified subset of version 114 blocks and preserves the exact original payload. Import results now expose a compatibility report with source version, decoded statement count, decoded source block IDs, identifiable unsupported IDs, full-decode status and native graph validation status. The UI distinguishes decoded imports from preserved-but-not-executable attachments. | Partial / major gap | Expand verified coverage using real exported fixtures, validate all field layouts against Automate, add import/export round-trip coverage and verify imports in the actual Automate app. This is not full 423-block coverage and no .flo writer is implemented. |
| MacroDroid compatibility | Apache-2.0 NexFlow parser/model/option mapper integrated for `.macro` and `.mdr` full-backup import. Supported source semantics map to native nodes; unsupported/disabled items remain inert OPAQUE_IMPORTED blocks or are reported as rejected. Original source payloads are retained, duplicate macro IDs are disambiguated, and import collisions create new drafts instead of overwriting existing workflows. | Partial (import subset) | Expand trigger/action/constraint coverage and validate with more real exports. No full-fidelity MacroDroid export or complete runtime parity is claimed. |
| Time-of-day scheduling | NexFlow local-time next-fire and one-shot stamping algorithms adapted for DAILY, WEEKDAYS, WEEKENDS, CUSTOM and ONCE. WorkManager chains are created only for currently approved flows; execution revalidates approval, revocation/edit cancels schedules, and hidden one-shot stamps survive editor saves. | Implemented (best-effort timing) | WorkManager is not exact-alarm delivery; validate Doze/OEM behavior on HONOR GFY-LX2 and consider optional exact-alarm permission support. |\n| Shizuku diagnostics | Shizuku permission/state integration and read-only diagnostic allow-list exist. | Implemented / source-present | Verify binder death/reconnect, permission revoked while active, Android 14 and HONOR behavior, and no privilege assumptions. |
| Rish terminal | Private script/DEX installation checks, per-command execution UI and bounded process output/time exist. Installation now fsyncs a same-directory temporary file and uses atomic replacement; if atomic replacement is unavailable, the existing working file is not deleted. Path traversal and empty replacement payloads are rejected. | Partial / security-sensitive | Add authenticity/provenance verification where upstream supports it; cancellation tests; child-process cleanup; ensure destructive commands remain separately gated and clearly warned. |
| Sandbox / safety | Virtual simulator and safety gate exist; README states real-world execution is disabled. | Implemented / source-present | Expand negative tests proving no Android side effects, imported flows remain inert, and every future executor has explicit admission, permission, consent, audit, cancellation and recovery. Keep live execution disabled until all gates pass. |
| Background reliability | Observation uses a user-controlled foreground service. WorkManager now provides durable, approval-gated TIME_OF_DAY execution chains and startup reconciliation. | Partial / device verification required | WorkManager timing is OS-managed and may be delayed by Doze or HONOR power management. Add exact-alarm option where appropriate, restart/process-death tests, and HONOR background-delivery verification. |
| Persistence | Room database and DAOs/repositories exist. | Implemented / device verification required | Schema migration matrix, restart persistence, concurrent writes, pruning/retention, backup/privacy review. |
| UI / accessibility | Compose terminal-style dashboard and Automation Studio exist. | Partial / device verification required | Screen-by-screen navigation tests, TalkBack semantics, large font, contrast, rotation, small-screen overflow, loading/error/empty states. |
| Release engineering | CI runs unit tests, emulator instrumentation and lint; debug APK is conditional on required checks. | In progress | Keep release gate fail-closed; add dependency/license/SBOM checks, static security analysis, artifact provenance, signed release configuration only after all gates. |

## High-priority parallel development order

1. **P0 — Build a traceable feature acceptance matrix.** Each requirement maps to source paths, test paths, status, known limitation, and acceptance criteria. No feature is green based on a UI label alone.
2. **P0 — Improve observation safely.** Add optional UsageStats-based coarse app foreground context only after explicit user-granted Usage Access; record only package-level app identity and timestamps needed for patterns. Make it independently toggleable and easy to stop/delete. No AccessibilityService keylogging or hidden screen capture.
3. **P0 — Expand third-party import compatibility incrementally.** MacroDroid `.macro`/`.mdr` import now has a supported subset with opaque preservation; expand only with fixtures. Continue Automate `.flo` format envelope, bounded varints/object references, unknown-block preservation and real fixtures. Never copy unlicensed code.
4. **P1 — Upgrade Automation Studio.** Implement graph canvas and explicit branch/loop editing, then exercise codec-validator-simulator-import/export as one integrated path.
5. **P1 — Close the learning loop.** Expand the new observation -> evidence -> hypothesis -> user explanation/edit/approval -> saved draft path; add review history and stronger confidence/timing calibration, with no automatic real-world execution.
6. **P1 — Harden Shizuku/Rish.** Lifecycle, cancellation, install rollback and target-device tests; maintain read-only diagnostics by default.
7. **P2 — Reliability and release quality.** Room migration/retention, background scheduling, accessibility, performance, dependency/license/security checks, and target HONOR validation.

## External engineering references and reuse policy

- Android UsageStatsManager API: https://developer.android.com/reference/android/app/usage/UsageStatsManager — requires the user to grant Usage Access in Settings; declaration alone does not grant access.
- Android background work guidance: https://developer.android.com/develop/background-work — WorkManager is recommended for persistent deferrable work; foreground services are for ongoing user-visible work.
- Shizuku: https://github.com/RikkaApps/Shizuku and https://github.com/RikkaApps/Shizuku-API — use official binder, permission and UserService lifecycle patterns; ADB-backed Shizuku is not root.
- Automate .flo research: https://github.com/stevendejongnl/automate-flo and its format/testing notes. The project is reverse-engineered, not an official format specification; its published research describes real-app fixture validation. Its repository did not declare a compatible licence in the earlier source review, so EVOLVE must not vendor/copy its code without a verified licence. Use format observations as research leads and independently validate every implementation.
- Android WorkManager API: https://developer.android.com/reference/androidx/work/WorkManager.

## Source reuse rules

Before any source is copied or adapted, verify the exact upstream repository, commit, licence file, copyright notices, maintenance status, Android/toolchain compatibility, transitive dependencies and security implications. Preserve notices for compatible permissive licences. GPL/copyleft code and unlicensed code are reference-only unless a deliberate legal review authorizes otherwise. Never import a third-party automation executor as a black box.

## Release definition

A feature is release-complete only when:
1. Its requirement is mapped to implementation and tests.
2. Unit tests pass on the release commit.
3. Relevant Android instrumentation tests pass.
4. Permission-denied, process-death, malformed-input and failure paths are tested.
5. Security/privacy boundaries are verified.
6. Device-specific behavior is tested on HONOR GFY-LX2 / Android 14 where applicable.
7. Documentation and UI accurately describe actual capability and limitations.

A green CI run is necessary but does not prove OEM behavior. No release APK is approved until the complete matrix is green and target-device acceptance is complete.
