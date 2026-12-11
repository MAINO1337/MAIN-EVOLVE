# MAINO EVOLVE — Deep Audit Gate

This audit is a release gate, not a claim that the application is already release-ready. Every feature must be tested at the model, persistence, integration, Android lifecycle, and target-device levels where applicable.

## Audit dimensions

| Area | Required evidence | Current status |
|---|---|---|
| Native flow codec | Encode/decode round trip; unknown node preservation; malformed input rejection | JVM regression tests added |
| Legacy workflow migration | Known and unknown step preservation; connector integrity | JVM regression test added |
| Graph validator | Duplicate IDs, dangling edges, invalid ports, fan-out, exactly one trigger, reachable nodes, bounded loops with both exits, branch completeness, unsafe shell commands | Hardened validator; regression tests added |
| Virtual simulator | Trigger mismatch, branch behavior, step budget, loop bound, virtual state isolation, external side-effect blocking | JVM regression tests added; further edge-case coverage required |
| Import service | File-size limit, malformed files, unsupported formats, native JSON and Macro interchange | JVM regression tests added; real Automate fixtures still required |
| Macro interchange | Trigger/action/constraint mapping and export/import behavior | JVM regression test added; proprietary backup compatibility not implemented |
| Automate binary format | Header validation, object graph decoding, unknown-block byte preservation, byte-exact writer round trip, real-app import | Not complete; opaque attachment only |
| Room persistence | DAO CRUD, restart persistence, schema migration, concurrent writes, pruning | Instrumentation and migration audit still required |
| Observation | Start/stop idempotency, permission denial, lifecycle stop, battery impact, event deduplication | Instrumentation and HONOR device audit still required |
| Learning and evolution | Deterministic fixtures, false-positive controls, bounded population, reproducibility, rollback | Further algorithmic tests required |
| Shizuku/Rish | Permission lifecycle, malformed install files, process timeout, output cap, cancellation, shell policy, Android 14 behavior | File validation and permission gates exist; runtime/device audit required |
| UI and accessibility | Screen navigation, editor state, import/export flows, large text, TalkBack, rotation | Emulator/UI audit required |
| Security and privacy | No hidden execution, no privilege escalation, local-only data, explicit consent for side effects | Simulator is virtual-only; real execution must remain disabled pending controls |
| Performance and resilience | Memory, CPU, battery, large flows, app restart, process death, storage limits | Target-device profiling required |

## Required release gates

1. Unit tests pass on the exact release commit; the current verification run was cancelled before producing a result, so test status remains unverified.
2. Android emulator instrumentation tests pass.
3. Android lint reports no unresolved release-blocking findings.
4. Room migration tests cover every supported schema version.
5. Import/export tests include valid, malformed, truncated, oversized, and unknown-version fixtures.
6. Simulator tests prove that external side effects cannot execute.
7. Shizuku/Rish tests prove permission checks, bounded I/O, cancellation, and safe failure behavior.
8. HONOR GFY-LX2 / Android 14 testing verifies lifecycle, background restrictions, permissions, battery use, and UI behavior.
9. CI now includes a debug APK build and artifact/report publication after tests, emulator tests and lint succeed.\n10. No APK is treated as release-ready until feature freeze and all mandatory gates pass.

## Current known limitations

- Automate binary files are recognised and retained as opaque source attachments; block-level decoding and round-trip writing are not complete.
- MacroDroid-style JSON interchange is not the proprietary MacroDroid encrypted full-backup format.
- Rish setup and process execution still require target-device validation, including timeouts and cancellation.
- Observation currently follows the app foreground lifecycle; persistent background observation is not complete.
- The automation simulator is intentionally virtual-only. Real-world action execution must not be enabled until consent, permission, audit-log, cancellation, and recovery controls are implemented.
- Full drag/drop canvas, dedicated branch/loop editing, and runtime scheduling remain outstanding.

A passing unit-test suite is necessary but not sufficient for release. The latest GitHub Actions attempt was cancelled during unit tests; no passing result or APK artifact is confirmed. Unverified device behavior must remain marked unverified. Unverified device behavior must remain marked unverified.
