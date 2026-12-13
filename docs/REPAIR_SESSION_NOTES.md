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
  `OPEN AUTOMATION STUDIO` but then incorrectly expected the standalone
  dashboard composable to render the destination screen. Updated the test to
  assert that the navigation callback was invoked instead.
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
