# MAINO EVOLVE — Persistent Engineering Progress Register

Last verified: 2026-12-24 (UTC)
Repository: MAINO1337/MAIN-EVOLVE
Target: HONOR GFY-LX2 / Android 14
Policy: only committed, integrated, passing work earns progress points. Pending branches and draft PRs are excluded.

## Verified score

**50/100 verified points (50%).**

| Category | Verified points | Evidence / limitation |
|---|---:|---|
| Core / DB | 12/20 | Room entities, DAOs and repositories are integrated. No schema change in this batch. Full migration and physical-device persistence audit remain outstanding. |
| Engine / Flow | 13/25 | Native graph editing, variables, safe expressions, semantic validation, sandbox simulation and the newly merged bounded local runtime are integrated. Runtime supports trigger matching, branching, explicit-input device conditions, variables, bounded loops, cancellable waits and local LOG_EVENT persistence. Real device/external actions, durable scheduler, and process-death recovery remain unimplemented. |
| AI / Observe | 8/20 | Opt-in foreground-app observation, recurrence evidence and proposal review are integrated. Persistent background learning and complete proposal-to-approved-execution journey remain outstanding. |
| Interop (.flo / MacroDroid / Shizuku) | 6/15 | Bounded .flo v114 parsing, conservative native translation and unknown-source preservation are integrated. MacroDroid remains JSON-style interchange; proprietary backup compatibility and target-device Shizuku validation are incomplete. |
| UI / UX | 6/10 | Automation Studio includes graph editing, validation, sandbox inputs and a local-run control with trace/results. Freeform drag/drop and physical-device UX/performance validation remain outstanding. |
| CI / Tests / APK | 5/10 | Exact PR branch JVM/Gradle, Android lint, branch verdict and Android 14 instrumentation passed. Post-merge main CI is queued; full release gate and production APK are not verified. |

Partial-category scoring remains capped at half its category weight. No release APK or physical HONOR device validation is claimed.

## 2026-12-24 — PR #56 local safe-flow runtime integration

- PR #56: https://github.com/MAINO1337/MAIN-EVOLVE/pull/56
- Scope: six changed files; 533 additions and 3 deletions; no database schema change.
- Exact PR head: `785e9a8f3791bd60f581293b34bb8a689bdd1f30`.
- Compare to prior main `ee86c402b834ebafbfda953a7413b6d4ccb4c71c`: 10 commits ahead, 0 behind.
- Review state: mergeable; no review threads or unresolved inline comments were returned.
- Branch CI run [51524273447](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51524273447) passed all three jobs: JVM tests + Gradle checks, Android lint, and branch verification verdict.
- Android 14 instrumentation run [51524279101](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51524279101) passed on the exact PR head. It includes a dashboard journey that opens Automation Studio, runs a local safe flow, and asserts the completed result. Artifact: [17743357358](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51524279101).
- Runtime tests cover local event dispatch, branch routing, variable assignment, bounded WAIT, blocked device actions, opaque imported blocks, DELAY_UNTIL rejection, explicit device-condition inputs, loop bounds, trigger mismatch and execution of supported translated .flo nodes.
- Safety boundary: only deterministic local contracts are enabled. Device-control and external effects fail closed without an approved provider. Runtime sandbox inputs are explicitly supplied and do not read live device state.
- Squash merge succeeded. Merge commit / new main SHA: `0f52b4c81749b52d2907505381a1a0fc937e3771`.
- Post-merge Branch CI [51594777267](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51594777267) and all-branches verification [51594777250](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51594777250) were queued when this register update was prepared. They are not recorded as passed.
- No branches or unrelated PRs were deleted. No tests were weakened. No APK was produced.

## Remaining release blockers and next priorities

1. Verify post-merge main CI on `0f52b4c81749b52d2907505381a1a0fc937e3771`.
2. Extend the local runtime with durable execution state, cancellation/recovery semantics and scheduler admission, preserving explicit approval gates.
3. Wire approved Android capability providers one at a time with permission/capability checks, audit trail and fail-closed fallback.
4. Complete Automate .flo decoding and export/round-trip diagnostics; retain opaque blocks losslessly.
5. Validate MacroDroid documented interchange and optional Shizuku/Rish capability detection.
6. Complete the Automate This observation → evidence → editable proposal → explicit approval → runtime journey.
7. Run Room migration, Android 14 emulator and target HONOR GFY-LX2 validation; profile RAM, CPU and battery.
8. Keep release APK blocked until all critical journeys, security checks, migration checks and release configuration gates pass.

## Historical records

Previous verified integration milestones and historical workflow failures remain in GitHub Actions history. Do not reinterpret old failed, cancelled, skipped or infrastructure-failed runs as passes, and do not erase them from reporting.

## 2026-12-24 — Accelerated delivery playbook

- PR #58: https://github.com/MAINO1337/MAIN-EVOLVE/pull/58
- Scope: documentation-only; added `docs/ACCELERATED_DELIVERY_PLAYBOOK.md` (126 lines).
- Exact PR head: `301394a8d23ae233d18026748880086cb6f651f1`.
- Branch CI run [51598003453](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598003453) passed all three jobs: JVM/Gradle, Android lint and branch verification verdict.
- Squash merge commit / new main SHA: `a44cbcd05310e390f329ecfb1abf5a6508f86aef`.
- Post-merge Branch CI run [51598447518](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598447518) was queued when this register entry was prepared; do not record as passed until completed.
- No product progress points awarded for a process/documentation-only merge. Verified product score remains 45/100.
- No APK produced; no physical HONOR GFY-LX2 validation performed.

## 2026-12-24 — Scheduler admission policy work in progress

- PR #59: https://github.com/MAINO1337/MAIN-EVOLVE/pull/59
- Branch: `feature/scheduler-admission-policy`; exact head `51b650a6ed42223b46aea0df70ad1d952655817c`.
- Added pure Kotlin `WorkflowAdmissionPolicy` and JVM tests for approval lifecycle, current dispatch approval, trigger enablement/match, cooldown eligibility, concurrency, capability authorization, invalid inputs and manual invocation boundaries.
- This policy is not yet wired to a durable scheduler and earns no integrated points until merged and verified.
- Branch CI run [51598336232](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598336232) and Android 14 instrumentation [51598351103](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598351103) were still running when recorded.
- PR #57 Android 14 instrumentation run [51595830516](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51595830516) remains in progress with no updated timestamp since 13:34:52Z; logs/artifacts were unavailable at the time of inspection. Do not merge PR #57 until the required check resolves.
- No APK produced; no physical HONOR GFY-LX2 validation performed.

## 2026-12-24 — Android 14 migration regression diagnosed and repaired on PR #57

- Failed instrumentation run [51595830516](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51595830516) was inspected using its uploaded artifact `pr-android-instrumentation-57`.
- Exact failure: `EvolveDatabaseInstrumentedTest.version4DatabaseMigratesPurposeColumnAndPreservesExistingDraft` created a v4 database and registered only `MIGRATION_4_5`, while the application schema was advanced to v6 and also requires `MIGRATION_5_6`.
- The new journal's own v5→v6 migration test passed; the defect was the legacy v4 fixture's incomplete migration registration.
- Fixed the fixture on `feature/persistent-run-journal-recovery` to register both migrations. Fix commit: `204c5993237484b04ef901366e0d3c0fdd984363`.
- New exact-head Android 14 instrumentation run [51598944689](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598944689) and Branch CI [51598933944](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598933944) were in progress when this register entry was prepared.
- Previous failed run retained in history; no test assertion removed or weakened.

## 2026-12-24 — Approved runtime dispatch vertical slice (PR #60)

- PR #60: https://github.com/MAINO1337/MAIN-EVOLVE/pull/60
- Branch: `feature/approved-workflow-dispatch`; latest source/test commit `356f07b55e43448f88deb2e787c56f2c07ba8bd9`.
- Adds `WorkflowAdmissionPolicy`, `ApprovedWorkflowDispatcher`, and JVM tests.
- Dispatcher now evaluates explicit lifecycle/current approval, trigger enablement/match, timing, caller concurrency and external capability gates before calling the existing `AutomationFlowRuntime`; applies existing loop/cooldown guard; adds an internal per-workflow active-execution reservation released in `finally`.
- Tests cover denial before runtime, real validated trigger→END execution, automatic trigger gates, capability/concurrency denial, cooldown and concurrent dispatch reservation.
- PR #60 remains open and its latest Branch CI [51599039602](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599039602) was queued. The preceding instrumentation attempt [51599030253](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599030253) was cancelled after the branch was updated; latest exact-head instrumentation is not yet complete.
- No progress points awarded until exact-head checks and Android 14 instrumentation pass, merge is completed, and post-merge main CI passes.

## 2026-12-24 — Verification queue snapshot

- PR #59 admission-policy-only Branch CI [51598336232](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598336232) completed successfully; Android 14 instrumentation [51598351103](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598351103) remained in progress.
- PR #57 corrected migration fixture checks remain pending as above.
- Main Branch CI for register commit `7506a1bca0dc55ecde6739b55c8d5b26decd2558` run [51598492893](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598492893) was queued.
- Product score remains 45/100 until an implementation PR is integrated and verified on main. PR #58 is a process-documentation merge and contributes no product points.
- No APK produced; no physical HONOR GFY-LX2 validation performed.

## 2026-12-24 — PR #57 merged: persistent workflow run journal

- PR #57 merged successfully with squash merge commit `47b9dfdeff29d2aa1c38199ee6daed0aff3aa43f`.
- Exact tested head: `204c5993237484b04ef901366e0d3c0fdd984363`.
- Branch CI [51598933944](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598933944): passed all jobs (JVM/Gradle, Android lint, branch verdict).
- Android 14 emulator instrumentation [51598944689](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598944689): passed.
- Migration fixture repair included the full v4→v5→v6 path; journal migration, DB reopen, interrupted-run recovery and journal invariants were verified by the instrumentation suite.
- Main SHA immediately after merge: `47b9dfdeff29d2aa1c38199ee6daed0aff3aa43f`. Post-merge main CI must still be checked before awarding points.
- Product scoring remains 45/100 pending successful post-merge verification.

## 2026-12-24 — Approved dispatcher CI verification

- PR #60 exact head `356f07b55e43448f88deb2e787c56f2c07ba8bd9`.
- Branch CI [51599039602](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599039602): passed all jobs (JVM/Gradle, Android lint, branch verdict).
- Android 14 emulator instrumentation [51599046182](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599046182): passed.
- PR #60 became non-mergeable after PR #57 advanced main. Its three-file implementation is being re-based onto current main in a clean integration branch; no duplicate implementation will be merged.
- PR #59 standalone admission-policy branch has passed exact-head checks [51598336232](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598336232) and Android instrumentation [51598351103](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51598351103), but is superseded by PR #60's integrated dispatcher and will not be merged separately.

## 2026-12-24 — PR #60 merged: approved workflow dispatch into runtime

- PR #60 merged successfully with squash commit `ebfb58b1417d568834b6d94e0527c7a7a827164a`.
- Exact tested head: `356f07b55e43448f88deb2e787c56f2c07ba8bd9`.
- Branch CI [51599039602](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599039602): passed all jobs (JVM/Gradle, Android lint, branch verdict).
- Android 14 emulator instrumentation [51599046182](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51599046182): passed.
- Integrated `WorkflowAdmissionPolicy` and `ApprovedWorkflowDispatcher` with the existing `AutomationFlowRuntime`. Explicit lifecycle and per-dispatch approval, automatic trigger gates, cooldown/timing, caller concurrency, external capability authorization, internal active-run reservation and loop protection are checked before execution.
- JVM tests verify rejected requests do not reach runtime, approved flows execute, and trigger/capability/concurrency/cooldown gates behave as intended, including simultaneous dispatch reservation.
- PR #57 journal integration is already present in main from merge commit `47b9dfdeff29d2aa1c38199ee6daed0aff3aa43f`.
- New main SHA: `ebfb58b1417d568834b6d94e0527c7a7a827164a`. Post-merge Branch CI is pending; score update is deferred until that run passes.
- PR #59 is now superseded by the integrated policy+dispatcher implementation and should not be separately merged (avoid duplicate policy class).
- No APK produced; no physical HONOR GFY-LX2 validation performed.


## 2026-12-24 — Durable approved workflow scheduling (PR #62, draft)

- PR: https://github.com/MAINO1337/MAIN-EVOLVE/pull/62
- Branch: `feature/durable-workflow-scheduling`; latest implementation head before this register update: `750ee6cac86cb8dd1d9de2a38e9bcf58153c3fc4`.
- Stacked on PR #61's exact head `996c67ff48cc5664b0d2eef4943c4744b3d43c1e`; PR #62 remains draft and must not merge before PR #61 is integrated and the stack is retargeted to main.
- Adds deterministic schedule validation, bounded elapsed-time recurrence, missed-occurrence skipping, Room v7 schedule persistence and v6→v7 migration, compare-and-set due claims, cancellation and stale-claim recovery.
- Adds WorkManager one-time execution through the existing approved dispatcher and persistent run journal. Scheduled work checks current APPROVED lifecycle and approval timestamp; unsupported device/external effects remain fail-closed. Runtime budget is bounded for background execution.
- Automation Studio exposes scheduling only for approved workflows; dashboard shows active schedules and provides cancellation. Android Doze/battery deferral is disclosed in the UI.
- Activity startup recovery excludes SCHEDULED journal rows; scheduled workers recover only stale SCHEDULED rows, avoiding interruption of active manual runs.
- Tests added for schedule validation, recurrence, approval/due-state gates, trigger matching, durable DB state, atomic claims, cancellation, v6→v7 migration preservation and scheduled/manual journal recovery isolation.
- Exact-head Branch CI and Android 14 instrumentation have not passed yet; current attempts are queued/pending. No product progress points awarded for this unmerged branch.
- No APK produced; no physical HONOR GFY-LX2 validation performed.
