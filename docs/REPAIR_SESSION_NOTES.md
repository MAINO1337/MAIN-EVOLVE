# Repair Session Notes

- Created isolated branch `repair/batch-5-verification` from
  `development/batch-5-learning-analysis-bounds`.
- Added a narrowly scoped Actions push trigger for `repair/**` branches while
  retaining manual dispatch. Ordinary development branches remain manual-only.
- Inspected the five-batch diff (11 commits, 11 changed files) and reviewed
  the modified simulator, validator, importer, learning engine, event
  repository, and added/modified tests.
- Confirmed the EventDao test double implements the currently declared DAO
  methods.
- Run #258 was cancelled during Gradle setup after a subsequent documentation
  commit was pushed to the same branch while concurrency cancellation was
  enabled. This is an interrupted run, not a test failure.
- No application source code has been changed during this inspection. Await
  the uninterrupted run before making speculative repairs.


## Major verification run #267 — instrumentation repair findings

- Inspected run #267, attempt 2 (run ID `48986865714`). The run completed with
  failure; lint jobs reported success, while 16 Android instrumentation jobs
  failed and two passed.
- Downloaded and inspected the instrumentation report artifacts for at least
  two failed branch jobs. Both reports identify the same deterministic failure
  in `EvolveDashboardInstrumentedTest.dashboardRendersCoreControlsAndOfflineStatus`:
  the test expected the old empty-observation text
  `No device events recorded yet. Keep the app open to observe network and system signals.`,
  but the dashboard implementations use different current copy, including
  `Enable observation to collect local network and system signals.`.
- The assertion was stale and was replaced with a stable, safety-critical
  dashboard assertion: `> Real-world automation: disabled`. This checks the
  explicit safety state without coupling the test to explanatory copy that
  differs between feature branches.
- Applied and committed this test-only correction on all 16 branches whose
  instrumentation jobs failed in run #267. Existing successful branches were
  left unchanged. No development branches or historical Actions runs were
  deleted, reset, or force-pushed.
- This correction is not yet verified by a new run. The original run is pinned
  to its original commit SHAs; rerunning its failed jobs would not test these
  newer commits. A fresh major workflow dispatch is required after the other
  infrastructure failures are classified.
- Separate environment symptoms were also observed in some job logs
  (emulator `device offline`, broken pipe, and boot instability). These are
  not repaired by changing the UI assertion and require separate diagnosis.
- APK remains blocked until a fresh run completes all required suites with no
  failures or skipped required checks.

## Run #290 failure audit and failed-only retry

- Retrieved the complete run #290 job collection (72 jobs): 21 failed, 50
  passed, and one skipped. The 21 failures comprise eight JVM/KSP jobs and
  thirteen Android instrumentation jobs.
- The eight JVM/KSP failures reported
  `java.lang.IllegalStateException: Empty schema file`. The subsequent
  run #292 passed all 23 JVM/Gradle jobs, confirming that the serialized
  Gradle/KSP execution repair addressed this failure class.
- The #290 instrumentation logs identified stale test compile arguments:
  missing Compose `assertExists` imports and missing
  `onExportAutomateFlo` callbacks on affected branch variants. Updated
  affected test files on:
  `feature/app-usage-context`,
  `feature/automate-this-observation`,
  `feature/flo-compatibility-reporting`,
  `feature/flo-byte-preserving-export`,
  `feature/flo-import-audit`,
  `feature/flo-import-hardening-readonly`, `main`, and
  `repair/batch-5-verification`.
- The #290 repair-branch instrumentation report showed the test clicked
  `OPEN AUTOMATION STUDIO` but did not reliably scroll the dashboard's long
  content to that button. Updated the test to scroll the button into view,
  click it, wait for Compose to idle, and assert the actual Automation Studio
  screen and its core controls.
- Run #292 completed with 23 JVM/Gradle successes and 23 lint successes.
  All 23 instrumentation jobs failed before tests ran because the Linux
  runners disabled hardware acceleration and the emulator was launched with
  `-accel off` without enabling TCG software CPU emulation. The emulator
  explicitly reported that software CPU emulation was unsupported unless
  `ANDROID_I_WANT_MY_TCG=yes` was set.
- Added `.github/workflows/repair-failed-only.yml` and
  `docs/verification/failed-only-targets.json`. The workflow snapshots the
  latest tips of only the 23 branches whose instrumentation jobs failed in
  #292, runs only Android instrumentation, enables TCG, and leaves the already
  passing JVM and lint suites untouched. It does not build an APK.
- Failed-only retry run #1: `49120482647`.
  Branch discovery completed successfully and produced 23 instrumentation
  jobs. At the time of this note, two jobs had started and the remaining
  jobs were queued; final results are pending.
- Next retry cycles must update the manifest to include only branches that
  remain failed. Do not rerun branches that pass, and do not enable the APK
  stage until all required verification suites have passed.

### Additional preflight source audit across the 23 failed instrumentation branches

- Audited each branch's dashboard instrumentation test against its Compose
  dashboard implementation before waiting for the emulator retry.
- Found and added the missing `androidx.compose.ui.test.assertExists`
  import on eight more branch tips:
  `development/batch-2-flow-input-hardening`,
  `development/batch-1-execution-safety`,
  `development/batch-5-learning-analysis-bounds`,
  `development/batch-4-import-resource-guards`,
  `development/batch-3-simulator-state-guards`,
  `development/batch-1-event-integrity`,
  `feature/flo-binary-reader-foundation`, and
  `feature/automate-flo-inspector`.
- Cross-checked the `onExportAutomateFlo` callback against each branch's
  `EvolveDashboard` signature. All branches that require the callback now
  provide it in the instrumentation test.
- Compared every static dashboard text assertion with the corresponding
  branch's dashboard source. Found one additional product defect on
  `feature/flo-version-capability-registry`: Automation Studio existed as a
  composable state but had no visible entry button. Restored the
  `OPEN AUTOMATION STUDIO` button so the existing test and user workflow
  have a real entry point.
- These nine branch-tip changes landed after failed-only run #1 snapshotted
  its matrix. They must be included in the next retry if their branch jobs
  do not already test the updated SHAs. Keep the next manifest restricted
  to failed checks plus any branch whose tested source SHA changed after
  the snapshot; do not rerun unchanged passing branches.

### Emulator acceleration root-cause refinement

- A deeper read of the #290 emulator launch log shows that the TCG environment
  variable was already set in that historical run. The runner reported that
  the current user lacked permission to use `/dev/kvm`, and the KVM group
  entry had no user member. The action therefore disabled Linux hardware
  acceleration and launched the emulator with `-accel off`.
- Run #292 removed the TCG override, so the emulator explicitly rejected
  software CPU emulation. Failed-only run #1 restores TCG as a fallback,
  but this alone is not the preferred final repair.
- The correct next infrastructure repair is to grant the Linux runner
  access to `/dev/kvm` before the emulator action using the documented KVM
  udev permissions rule, then allow hardware acceleration. If run #1's
  TCG fallback fails to boot, apply that KVM-permission fix and rerun only
  the branches still failing; do not rerun any passed instrumentation job.


## 2026-12-13 — Failed-only retry follow-up

- Failed-only run #1 (GitHub run ID 49120482647) exposed a repeated Android instrumentation compile error: `import androidx.compose.ui.test.assertExists` was unresolved in the dashboard instrumentation test. The Compose UI test dependency was present; the invalid explicit import was the common source failure.
- Removed only that import from the test file on 20 affected branch tips. Existing `.assertExists()` calls were retained; the next run must verify that these calls compile and execute on the actual Android emulator.
- The other observed failure was Maven Central HTTP 429 while resolving `kotlinx-coroutines-test-jvm:1.7.3`, a transient dependency-download failure rather than an application assertion failure. It remains in the instrumentation retry scope.
- Updated `docs/verification/failed-only-targets.json` to test the 20 changed branch tips. New selective run #2 was created (run ID 49138818168) and is pending behind run #1 because workflow concurrency does not cancel in-progress runs.
- Three unchanged branches whose prior instrumentation jobs passed were excluded. JVM and lint remain excluded because run #292 verified all 23 JVM and all 23 lint jobs successfully.
- No APK is authorized until the complete required verification gate passes.
