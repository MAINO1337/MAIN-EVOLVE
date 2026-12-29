Last verified: 2026-12-29 23:52 SAST — Phase 5 merge commit `51280bcaa1dda424f58e5cf949e56d60dd8bd764`; post-merge Branch CI [52621046152](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621046152) and Android 14 instrumentation [52621046228](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621046228) both completed / success; Android artifact inspected.

Repository: MAINO1337/MAIN-EVOLVE
Target: HONOR GFY-LX2 / Android 14
Policy: only committed, integrated, passing work earns progress points. Pending branches and draft PRs are excluded.

## 2026-12-29 — Phase 5 merged and post-merge main verified

- PR #106, `refactor(ui): centralize Material 3 theme and visual tokens`, was merged by squash after exact-head review and verification. It contained 5 focused commits and 5 changed files. Merge commit and main SHA at this checkpoint: `51280bcaa1dda424f58e5cf949e56d60dd8bd764`.
- Exact PR head `bdaf46b166abbd0d829efe53784e4aa5ca5fb249`: Branch CI [52619497558](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52619497558) completed / success; all nine jobs passed. Preflight passed 46 Python tests and dependency governance passed with 473 locked dependencies, 820 verified components, 1,423 SHA-256-verified artifacts and 53/53 immutable workflow action references.
- Exact PR head Android 14 instrumentation [52619497465](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52619497465) completed / success. Artifact [18186533132](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52619497465/artifacts/18186533132) was downloaded and inspected: **18 tests, 0 failures, 0 errors, 0 skipped**.
- Post-merge main Branch CI [52621046152](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621046152) completed / success on exact merge SHA `51280bcaa1dda424f58e5cf949e56d60dd8bd764`; all nine jobs passed.
- Post-merge main Android 14 instrumentation [52621046228](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621046228) completed / success on exact merge SHA. Artifact [18187535664](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621046228/artifacts/18187535664) was downloaded and inspected: **18 tests, 0 failures, 0 errors, 0 skipped**.
- Centralized the existing visual language in `ui/theme/EvolveTheme.kt`: 15 semantic palette colors, dark Material 3 color roles, typography, shape tokens and the 9–13sp diagnostic/workflow type scale. Dashboard and Automation Studio no longer define local hard-coded color or font-size literals. MainActivity applies the same theme across both Navigation destinations.
- Existing color values were retained. WCAG contrast was measured for existing foreground tokens against the four dark surfaces; lowest observed ratio was 5.40:1 (muted text on elevated surface). Instrumentation asserts primary/surface roles, body typography, preserved default text-style metrics and medium shape.
- No Room schema, persistence, workflow execution, Shizuku/Rish, observation, permissions or background-service behaviour changed. No new dependencies. Phase 5 is presentation infrastructure and adds **0 product points**.
- Product score remains **54/100**: Core/DB 12/20 (60%); Engine/Flow 15/25 (60%); AI/Observe 10/20 (50%); Interop (.flo/MacroDroid/Shizuku) 6/15 (40%); UI/UX 6/10 (60%); CI/Tests/APK 5/10 (50%). No points awarded for architecture/theme-only changes or CI.
- PR #83 remains open and unmerged: 85 commits, head `a3bbbdda312fdaff6b9b62de33c45c7e3104a74b`, base `4478561047520dc1aaa75de2518c05c6cbc09fe7`. Its Shizuku lifecycle proof remains on its own PR head; integration requires deliberate reconciliation with current main and explicit user approval. Do not merge PR #83.
- Open PR count at this checkpoint: 68.

## 2026-12-29 — Recovering Dependabot PR #101 dependency verification failure

- PR #101 (`org.json:json` 20261213) exact failing head `ec8338e7ddad98526e96ba580085ea2b68129781` failed Branch CI [52615336679](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52615336679); Android instrumentation [52615336620](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52615336620) passed.
- Root cause was exact and limited: `gradle/verification-metadata.xml` lacked SHA-256 verification entries for `json-20261213.jar` and `json-20261213.pom`. The Gradle lockfile already correctly resolved `org.json:json:20261213`; no lockfile edit was needed.
- An isolated repair branch generated dependency verification metadata by running the complete debug/release build, debug/release unit tests, Android test APK build and debug/release lint with Gradle 9.8.1. Bootstrap run [52621451069](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621451069) completed / success; artifact [18188345040](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52621451069/artifacts/18188345040) inspected. The generated metadata contains the exact two missing artifacts and Gradle-computed SHA-256 values.
- Only `gradle/verification-metadata.xml` was committed to the Dependabot branch, as commit `5316886a800968b0b94fcb58feb9ec6ac86f9152`. The lockfile remains byte-identical. Exact-head Branch CI [52622338862](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52622338862) and Android instrumentation [52622338793](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52622338793) are queued/in progress at this checkpoint; do not claim PR #101 recovered until both gates complete successfully.
- The isolated bootstrap branch is separate from main and the Dependabot PR; its temporary workflow is not part of main or PR #101.

### Current A-to-Z state

- Phases 0–5: implementation and required gates verified. Phases 2–5 are integrated into main. Phase 1 Shizuku lifecycle evidence remains on PR #83 and is not integrated pending reconciliation and explicit approval.
- Phase 6 is next: add ktlint, Detekt and kotlinx-serialization with explicit plugin/library versions, dependency locks and SHA-256 verification metadata; add focused lint/static-analysis/serialization regression tests. Do not change existing serialized formats or persisted Room data without compatibility/migration coverage.
- Phase 7: security/Rish/docs/permissions; Phase 8: testing power-up; Phase 9: WorkManager/performance; Phase 10: signed release pipeline.
- Production signing and physical HONOR GFY-LX2 validation remain outstanding.

### Next three engineering priorities

1. HIGH — Phase 6 ktlint, Detekt and kotlinx-serialization with exact-head Branch CI and Android 14 verification.
2. MEDIUM — refresh PR #101 exact-head Branch CI and Android 14 runs; if both pass, complete compatibility review before merging the dependency update.
3. LOW — reconcile PR #83's 85-commit Shizuku stack with current main, refresh lifecycle evidence and obtain explicit merge approval.

Repository: MAINO1337/MAIN-EVOLVE
Target: HONOR GFY-LX2 / Android 14
Policy: only committed, integrated, passing work earns progress points. Pending branches and draft PRs are excluded.

## 2026-12-29 — Phase 4 merged and post-merge main verified

- PR #105, `refactor: adopt MVVM, Koin, Navigation and DataStore`, was squash-merged by repository owner after exact-head verification. It contained 11 focused commits and 17 changed files. Merge commit and current main SHA at this checkpoint: `061954ad12a44cc0c612a0ca97a324931839520b`.
- Exact PR head `8d99ce3f23d826ed767e071ce573343601e1e082`: Branch CI [52613136554](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52613136554) completed / success. All nine jobs passed: preflight, Android debug lint, five JVM shards, aggregate JVM/Gradle checks and branch verdict. Preflight passed 46 Python tests. Dependency governance passed with 18 versions, 4 plugins, 27 libraries, 473 locked dependencies, 820 verified components, 1,423 SHA-256-verified artifacts and 53/53 immutable workflow action references.
- Exact PR head Android 14 instrumentation [52613136586](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52613136586) completed / success. Artifact [18183988153](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52613136586/artifacts/18183988153) was downloaded and inspected: **17 tests, 0 failures, 0 errors, 0 skipped** on Android 14 emulator-5554. Coverage includes Activity navigation, Room migration chain, existing Room persistence/history, workflow DAO lifecycle, durable run journal, legacy SharedPreferences-to-DataStore migration and dashboard navigation callback.
- Initial Android attempt [52598775235](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52598775235) failed only because the new navigation test asserted a dashboard title without scrolling it into view. The artifact identified the precise assertion. Commit `8d99ce3f23d826ed767e071ce573343601e1e082` corrected the test's viewport handling; the full suite then passed. No production code was bypassed or test disabled.
- Post-merge main Branch CI [52614792644](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52614792644) completed / success on exact merge SHA `061954ad12a44cc0c612a0ca97a324931839520b`; all nine jobs passed.
- Post-merge main Android 14 instrumentation [52614792338](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52614792338) completed / success on the exact merge SHA. Artifact [18183094541](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52614792338/artifacts/18183094541) was downloaded and inspected: **17 tests, 0 failures, 0 errors, 0 skipped**.
- Phase 4 adds Koin 4.2.2 dependency injection, a constructor-injected app module, lifecycle-scoped `EvolveViewModel`, Navigation Compose 2.10.2 dashboard/Automation Studio destinations, and Preferences DataStore 1.3.0. MainActivity now delegates Room/repository observation, settings persistence, recovery gating and approved local workflow dispatch to the ViewModel while retaining Android platform boundaries (permissions, SAF, foreground service, Shizuku/Rish).
- Existing `evolve_settings` SharedPreferences values are migrated into DataStore; observation defaults remain off and app-activity observation remains optional and Usage Access gated. Instrumentation explicitly tests migration preservation and navigation round-trip. Room schema version and migrations 1–6 are unchanged; workflow admission, durable journal recovery, local-only action allow-list, Shizuku/Rish restrictions, minSdk 29, targetSdk 35 and Java/Kotlin 17 are preserved.
- Dependency lock and SHA-256 verification metadata now include the Phase 4 dependencies. The temporary metadata-bootstrap workflow was removed after its generated blobs were committed. No temporary workflow remains.
- Phase 4 is architecture and behaviour-preservation work, not a separately scored user-facing feature. Product score remains **54/100**: Core/DB 12/20 (60%); Engine/Flow 15/25 (60%); AI/Observe 10/20 (50%); Interop (.flo/MacroDroid/Shizuku) 6/15 (40%); UI/UX 6/10 (60%); CI/Tests/APK 5/10 (50%). No points added for architecture-only changes or CI.
- PR #83 remains open and unmerged: 85 commits, head `a3bbbdda312fdaff6b9b62de33c45c7e3104a74b`, base `4478561047520dc1aaa75de2518c05c6cbc09fe7`. Its Shizuku lifecycle evidence is verified on its own head, but it is behind current main and must be reconciled deliberately. Explicit user approval is required before merging PR #83. No merge was performed by this batch.
- Open PR count at this checkpoint: 68. Dependabot PR #101 has active verification run [52615336679](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52615336679) and Android instrumentation run [52615336620](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52615336620); both are preserved and must be refreshed before further dependency-update work.
- Release readiness: debug/release builds and release unit tests were already verified in Phase 3, and Android 14 emulator instrumentation is green. Production signing/release pipeline and physical HONOR GFY-LX2 validation remain unproven. No production-ready APK is claimed.

### Current A-to-Z state

- Phases 0–4: implementation and required gates verified. Phases 2–4 are integrated into main. Phase 1 Shizuku lifecycle evidence remains on PR #83 and is not integrated pending reconciliation and explicit approval.
- Phase 5 is next: centralize the UI theme without changing existing screen behaviour or accessibility contrast. Establish shared Material 3 color/typography/shape tokens and regression coverage, then verify exact-head Branch CI and Android 14 instrumentation.
- Phase 6: ktlint, Detekt and kotlinx-serialization; Phase 7: security/Rish/docs/permissions; Phase 8: testing power-up; Phase 9: WorkManager/performance; Phase 10: signed release pipeline.
- Physical HONOR GFY-LX2 validation remains outstanding.

### Next three engineering priorities

1. HIGH — Phase 5 central UI theme and Compose visual regression coverage.
2. MEDIUM — reconcile PR #83's 85-commit Shizuku stack with current main, refresh its exact-head lifecycle evidence, and obtain explicit merge approval.
3. LOW — refresh and audit active Dependabot PR #101 and remaining dependency updates against the integrated AGP 9 / Gradle 9.8.1 toolchain.

## 2026-12-29 — Phase 3 merged and post-merge main verified

- PR #104, `build: upgrade Android toolchain to supported Gradle 9 stack`, was merged by squash after full diff review, no unresolved review threads, clean mergeability and exact-head verification. PR contained 16 commits and 16 files. Merge commit and current main SHA: `cd9bdd090d7889fff5c1aef1ecb36967959aa5e4`.
- Exact PR head `71a17486fd1b3b339c0a08c91a5d7cb21bdc6e25`: Branch CI [52590833258](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52590833258) and Android 14 instrumentation [52590833183](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52590833183) both completed / success. Branch CI passed all nine jobs: 46 Python preflight tests; Android debug lint; five JVM shards; aggregate JVM/Gradle gate; branch verdict. Dependency governance passed with 15 versions, 4 plugin aliases, 23 library aliases, 441 locked dependencies, 714 verified components, 1,262 SHA-256-verified artifacts and 53/53 immutable workflow action references.
- Exact-head release gate executed `:app:testReleaseUnitTest`, `:app:assembleRelease` and `:app:lintRelease` successfully. Release JUnit artifact [18174014710](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52590833258/artifacts/18174014710) was downloaded and inspected: **246 tests, 42 suites, 0 failures, 0 errors, 0 skipped**. Debug lint and all other four JVM shards passed.
- Exact-head Android artifact [18174422113](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52590833183/artifacts/18174422113) was downloaded and inspected: AndroidJUnitRunner reports **15 tests, 0 failures, 0 errors, 0 skipped** on Android 14 emulator-5554.
- Phase 3 root-cause repairs were independently verified: debug/release test variants retained under AGP 9; Compose BOM/Kotlin stdlib locks aligned on release test classpaths; stale KSP and Kotlin compiler-plugin locks reconciled on the release unit-test classpath. Configuration-specific governance regression tests now enforce these constraints.
- Post-merge main Branch CI [52592698077](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52592698077): **completed / success** on exact main SHA `cd9bdd090d7889fff5c1aef1ecb36967959aa5e4`. All nine jobs passed. The post-merge preflight reran 46 Python tests and dependency governance. Five JVM shards and lint reused the exact source/config-fingerprinted green pass recorded on the PR head; the aggregate gate and main verdict passed.
- Post-merge Android 14 instrumentation [52592697911](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52592697911): **completed / success** on exact main SHA. Artifact [18175381626](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52592697911/artifacts/18175381626) was downloaded and inspected: **15 tests, 0 failures, 0 errors, 0 skipped**.
- Actions inventory [52592697614](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52592697614) remained in progress at the time of this record. It is a non-gating inventory job; preserve it and refresh its final state. No active verification jobs remain.
- Toolchain now in main: AGP 9.4.1, Gradle 9.8.1, Kotlin 2.5.0, KSP 2.3.16, Compose BOM 2026.12.00, compileSdk 37.1 / Build Tools 36.0.0. minSdk 29, targetSdk 35 and Java/Kotlin target 17 remain unchanged. AGP built-in Kotlin is enabled; the obsolete Kotlin Android plugin and `kotlinOptions` are removed.
- No Room schema/migration or runtime feature was changed. Phase 3 is build/CI infrastructure only and earns **0 product points**.
- Product score remains **54/100**: Core/DB 12/20 (60%); Engine/Flow 15/25 (60%); AI/Observe 10/20 (50%); Interop 6/15 (40%); UI/UX 6/10 (60%); CI/Tests/APK 5/10 (50%). The 54 points are existing verified product functionality; Phase 3 adds no product points.
- PR #83 remains open and unmerged: 85 commits, head `a3bbbdda312fdaff6b9b62de33c45c7e3104a74b`, still based on old main `4478561047520dc1aaa75de2518c05c6cbc09fe7`. It is deliberately not merged; explicit user approval is required. It requires deliberate reconciliation against the new main before integration. No physical HONOR GFY-LX2 validation is established.
- Open PR count at this checkpoint: 68. Dependency update PRs #97, #98, #101 and #102 are open and need compatibility review against the newly integrated toolchain; do not merge them blindly.
- Release status: release variant assembles and release lint passes, but no production signing/release pipeline or physical HONOR device validation is proven. Do not label any generated debug/CI APK production-ready.

### Current A-to-Z state

- Phases 0, 1, 2 and 3: verified; Phases 2 and 3 are integrated into main. Phase 1 lifecycle proof remains on PR #83 and is not integrated because its 85-commit PR requires explicit approval.
- Phase 4 is next: implement the authorized MVVM/Koin/Navigation/DataStore architecture refactor without changing product behavior or Room schema. Use an isolated branch, small commits, targeted unit/instrumentation coverage, then exact-head Branch CI and Android 14 verification.
- Release signing and production pipeline remain Phase 10; physical HONOR GFY-LX2 validation remains outstanding.
- Next three engineering priorities:
  1. HIGH — Phase 4 MVVM/Koin/Navigation/DataStore refactor and regression coverage.
  2. MEDIUM — reconcile PR #83's 85-commit Shizuku stack with current main, preserve its security boundaries, and obtain explicit merge approval.
  3. LOW — audit Dependabot PRs #97, #98, #101 and #102 against the tested AGP 9 / Gradle 9.8.1 toolchain.

## 2026-12-29 — Phase 2 merged and post-merge main verified

- PR #93 (dependency/build integrity foundation) was merged by squash after exact-head verification. Merge commit and main SHA: `35677570213aff3527a1d45a7114899ed23b640a`. PR #93: 6 commits, 14 files; no runtime feature or Room schema change.
- Exact PR head `4c3a45fec9cbd57bd51d43e2183110018773e784`: Branch CI [52438769575](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52438769575) and Android 14 instrumentation [52438769563](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52438769563) passed. Preflight reran 39 Python tests and dependency governance; Android instrumentation reused the identical verified source/config + test-scope pass from code head `cf955cf`.
- Post-merge main Branch CI [52439082835](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52439082835): **completed / success** on exact main SHA. All nine jobs passed: preflight, Android lint, five JVM shards, aggregate JVM/Gradle gate and branch verification verdict.
- Post-merge main Android 14 instrumentation [52439082826](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52439082826): **completed / success** on exact main SHA. Artifact [18110387024](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52439082826/artifacts/18110387024) was downloaded and inspected; AndroidJUnitRunner reports **15 tests, 0 failures, 0 errors, 0 skipped** on emulator-5554 / Android 14.
- Actions inventory run [52439082805](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52439082805) was still running at the time of this update; it was preserved and not cancelled. It is an inventory job, not a failing verification gate.
- Product score remains **54/100**. Phase 2 is build/CI infrastructure only and earns no product points.
- PR #83 remains open and unmerged on head `a3bbbdda312fdaff6b9b62de33c45c7e3104a74b`. It is now behind main after PR #93; it will be synchronized deliberately after Phase 3 so the 76-commit Shizuku PR is not needlessly rebased twice. Do not merge PR #83 without explicit user approval.
- Phase 3 has since been completed and integrated as PR #104; see the post-merge verification record at the top of this file. The next A-to-Z priority is Phase 4: the authorized MVVM/Koin/Navigation/DataStore architecture refactor.
- No production-signed APK or physical HONOR GFY-LX2 validation is established.


## 2026-12-29 — A-to-Z remediation Phases 1 and 2 verified

### Phase 1 — PR #83 Shizuku lifecycle and Android 14 instrumentation

- PR #83 remains open and unmerged on exact head `a3bbbdda312fdaff6b9b62de33c45c7e3104a74b`; main remains `4478561047520dc1aaa75de2518c05c6cbc09fe7`. This 76-commit PR is not merged; explicit user approval is required before merging it.
- Exact-head Branch CI [52389873876](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52389873876) and Android instrumentation [52389873871](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52389873871) completed successfully. Both reused the exact source/config-fingerprinted pass from the immediately preceding code-bearing head because the only later commit `a3bbbdda` changed `PROGRESS.md` and `docs/REMEDIATION_PLAN.md`; no application or instrumentation source changed.
- The underlying full Android 14 run [52388573402](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52388573402), on code head `35f9d694d3e508ff9cd339a235f2899fe3ddc35f`, executed 28 instrumentation tests: 0 failures, 0 errors, 0 skips. All seven Shizuku integration tests passed.
- Artifact [18090165165](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52388573402/artifacts/18090165165), SHA-256 `bac66c2e62fa9a952e3a5a8b6c34034b7b1b92587d74ef2178087bc944bc0990`, was downloaded and inspected. It records official Shizuku Manager authorization, revocation and re-grant; PackageManager state changed from granted to denied and back to granted; EVOLVE stopped on revocation; Shizuku server PID 2258 survived; a fresh EVOLVE process entered permission-required fallback while permission remained denied; and a new EVOLVE process recovered the production UserService Binder after official Manager re-grant. Four focused direct AndroidJUnitRunner sessions passed, including initial authorization, re-grant, fresh-process fallback and Binder recovery.
- The Android 14 emulator evidence does not establish compatibility on the physical HONOR GFY-LX2. Physical-device validation remains outstanding.

### Phase 2 — dependency and build integrity foundation (PR #93)

- PR #93 exact head: `cf955cf38fd46d4d3c9bd158de773b30725b63ee`; branch `remediation/phase-2-dependency-governance-20261228`; base/main `4478561047520dc1aaa75de2518c05c6cbc09fe7`. PR remains open and unmerged pending final integration.
- Branch CI [52395174053](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52395174053): **completed / success** on the exact head. Preflight passed **39 Python regression tests**. Dependency governance passed with 15 version entries, 5 plugin aliases, 23 library aliases, 265 locked dependencies, 443 verified components, 797 SHA-256-verified artifacts and **53/53 immutable workflow action references**. All branch CI jobs, including Android lint, five JVM shards, aggregate JVM/Gradle gate and branch verdict, passed.
- Android 14 instrumentation [52395174104](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52395174104): **completed / success** on the exact head. Artifact [18092955249](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52395174104/artifacts/18092955249) was downloaded and inspected: **15 tests, 0 failures, 0 errors, 0 skips** on emulator-5554 / Android 14.
- Phase 2 centralizes the existing plugin/library versions in `gradle/libs.versions.toml`, enables app dependency locking, commits `app/gradle.lockfile` and SHA-256 `gradle/verification-metadata.xml`, pins the Gradle 8.9 distribution checksum, validates the wrapper, pins workflow actions to immutable SHAs and configures free weekly Dependabot Gradle/GitHub Actions updates. The temporary metadata bootstrap workflow was removed after metadata generation. Existing Android/AGP/Kotlin/KSP/Room/Compose/Shizuku versions were preserved; no Room schema or runtime behavior was changed.
- An earlier Phase 2 CI failure on head `d5e9c828e721a561255d350ec64d6052919ef0ef` exposed a malformed inline-dependency regex in the new governance validator. It was repaired, covered by a regression test, and the corrected validator passed on exact final head `cf955cf`. The earlier failure remains in Actions history; it was not hidden or retried as a pass.
- CI/build governance work earns no product points. Verified product score remains **54/100**: Core/DB 12/20, Engine/Flow 15/25, AI/Observe 10/20, Interop 6/15, UI/UX 6/10, CI/Tests/APK 5/10.

### Current gates and blockers

- Phase 0 baseline: complete on the previously recorded exact-main verification.
- Phase 1: exact-head CI green; PR #83 remains unmerged by explicit-approval rule.
- Phase 2: exact-head Branch CI and Android 14 instrumentation green on `cf955cf`; integration is pending.
- Phase 3 is the next A-to-Z priority: inspect current Gradle/AGP/Kotlin/KSP compatibility, select a tested toolchain upgrade, and verify on an isolated branch without changing PR #83 or active jobs.
- No production-signed APK, release pipeline, or physical HONOR GFY-LX2 validation is proven.


## 2026-12-27 — PR #82 post-merge main verification completed

- Main HEAD verified as `e8c0b8b7026fb6f0799cf61ff2ee7651bf953336`; both requested workflow runs report this exact SHA, and the live `main` branch currently points to it.
- Branch CI [52018875255](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875255): **completed / success**, attempt 1. All nine jobs passed: fast source/CI preflight, Android lint, five JVM shard jobs, aggregate JVM/Gradle gate and branch verification verdict. No failed or cancelled jobs.
- Preflight job [160838268212](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875255): all **30 Python regression tests passed**; source preflight returned `ok: true`, zero errors, **38 JVM test sources** with shard assignment engine 20, automation 9, observer-terminal 6, data 3, compat 0. No AIDL sources were present in this source snapshot.
- Five JVM shard jobs and Android lint passed by reusing exact-fingerprint successful ledger results: their Gradle/lint execution steps were skipped by design, not failed. Aggregate JVM/Gradle gate and branch verdict both passed. Timing artifact [17940135155](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875255/artifacts/17940135155) reports `no_timing_data` (0 reports/classes/testcases, 0 seconds) because reused test tasks did not generate fresh JUnit reports. Artifact SHA-256: `81e5a8d578273fadd7df515c9c7bed6055697cd43aa69aca080f1ae54370d754`; expires 2027-01-09.
- Preflight artifact [17939661205](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875255/artifacts/17939661205) confirms `ok: true`, 38 JVM sources and the shard counts above. Artifact SHA-256: `a046c9064d692f0168e526d70278cbb089aabe98d3b6fc8ade42924d5ce0a516`; expires 2027-01-09.
- Android 14 instrumentation [52018875138](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875138): **completed / success**, attempt 1. Scope selection, full-main instrumentation and aggregate emulator verdict all passed. Instrumentation job [160838329743](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875138) ran `:app:connectedDebugAndroidTest` on Android 14 emulator `emulator-5554`; **14 tests, 0 failures, 0 errors, 0 skipped**; Gradle reported BUILD SUCCESSFUL.
- Android instrumentation artifact [17939133924](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52018875138/artifacts/17939133924) was downloaded and inspected. It contains JUnit XML, HTML reports, test logs, emulator diagnostics and per-test logcats. Artifact SHA-256: `f063fbcf2129cfd5bc816be18c8738954d7b32de9b58742b546b7c70e17c80bd`; expires 2027-01-09. The 14 passing tests cover database persistence/migration, workflow DAO lifecycle, journal durability/recovery and dashboard rendering.
- All 12 workflow job logs were fetched. No failed steps or test/build failures were found. Only non-blocking GitHub Actions Node.js 20 deprecation warnings were observed.
- Product score remains **54/100**; PR #82's cancellation/resource-cleanup repair is now integrated and verified, but no new points are assigned without a category-level product scoring reassessment. CI-only improvements do not earn product points.
- No release APK or physical HONOR GFY-LX2 validation is established by hosted emulator CI. No source changes were made in this verification pass; this register update is the only change.
- No active jobs were cancelled, restarted or overwritten.

## Current main verification and live backlog

- Main integration commit: `e8c0b8b7026fb6f0799cf61ff2ee7651bf953336` — squash merge of PR #82, Rish cancellation and child-process cleanup.
- Main Branch CI [52009037081](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037081): **completed / success** on the exact main commit. All nine jobs passed, including five JVM shard jobs, Android lint, preflight, aggregate JVM/Gradle gate and branch verdict. The JVM and lint execution steps reused exact-fingerprint successful results where indicated by the workflow; those steps were skipped by design, not failed.
- Main Android 14 instrumentation [52009037096](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037096): **completed / success** on the exact main commit. Full-main job [160806884425](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037096) completed every step successfully. Uploaded artifact [17936071300](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037096/artifacts/17936071300) contains the JUnit XML and emulator diagnostics; JUnit reports **14 tests, 0 failures, 0 errors, 0 skipped**. The emulator report includes database migration/journal lifecycle tests and the dashboard smoke test.
- The instrumentation log contains no test/build failure. Non-blocking runner deprecation warnings were emitted during cleanup. Artifact SHA-256: `f2a33e173abc5e849c742d011b871fbfd65b54433dffd64d534a70fa846287fb`; retention expiry 2027-01-09.
- Main Branch CI after the first register update [52010045774](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010045774): **completed / success** on exact head `a741b1c7554d1831f82c8adabcde2ab391e589a4`. All nine jobs completed successfully, including preflight, five JVM shard jobs, Android lint, aggregate JVM/Gradle gate and branch verdict. The requested preflight job [160810046606](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010045774) passed all steps; Python CI suite: **30 tests passed**, source preflight: **37 JVM test sources, zero errors**. JVM and lint execution tasks were skipped because exact-fingerprint successful checks were reused; the run remains successful.
- Run 52010045774 artifacts were downloaded and inspected: timing profile [17936506508](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010045774/artifacts/17936506508) reports `no_timing_data` (0 reports/classes/testcases; all relevant cached Gradle test tasks skipped), and preflight artifact [17936421842](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010045774/artifacts/17936421842) reports `ok: true`, 37 JVM sources and shard counts engine 20, automation 9, observer-terminal 5, data 3, compat 0. Artifact digests: timing `b715d42a8f21fadbb8c760f34df105396798741848361597f1896da8c6463ef9`; preflight `33e1edc7d678b713be7277955c1bdd5c2ebbbe5a4975040ed522c43d4c12d6ce`. Both expire 2027-01-09.
- Main Branch CI after the second register update [52010436962](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010436962): **completed / success** on exact head `85cdc856a45064eaf40abff0f149ed19322f609d`. All nine jobs passed: fast preflight, five JVM shard jobs, Android lint, aggregate JVM/Gradle gate and branch verification verdict. Requested preflight job [160811285510](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010436962) passed every step; Python CI regression suite: **30 tests passed**, source preflight: **37 JVM test sources, zero errors**. The five JVM shard jobs and Android lint reused exact-fingerprint successful pass-ledger results, so their Gradle/lint execution steps were skipped by design; the aggregate gate and branch verdict passed.
- Run 52010436962 artifacts were downloaded and inspected: timing profile [17936552094](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010436962/artifacts/17936552094) reports `no_timing_data` (0 reports/classes/testcases; 0 seconds) because test reports were not produced by the reused Gradle tasks; preflight artifact [17936277119](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010436962/artifacts/17936277119) reports `ok: true`, 37 JVM sources and shard counts engine 20, automation 9, observer-terminal 5, data 3, compat 0. Artifact digests: timing `67118e08532686e4002ae29505c6b5f11d427f2141e0b30721019461f8d6190a`; preflight `3f09ff814e329dd0b0b3521ba0700c306a7ef47f6ebd362eada65ee3f501ea0f`. Both expire 2027-01-09. Logs show only non-blocking Node.js/dependency deprecation warnings; no failing steps or test errors.
- Main Branch CI after the third register update [52010762126](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010762126): **completed / success** on exact head `96899b29f8e4cc5ee58d05c50c29e189772de4bf`. All nine jobs passed: fast preflight, five JVM shard jobs, Android lint, aggregate JVM/Gradle gate and branch verification verdict. Requested preflight job [160812330258](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010762126) passed every step; Python CI regression suite: **30 tests passed**; source preflight: **37 JVM test sources, zero errors** (engine 20, automation 9, observer-terminal 5, data 3, compat 0).
- Run 52010762126 logs and both uploaded artifacts were fetched and inspected. Timing profile [17936502021](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010762126/artifacts/17936502021) reports `no_timing_data` (0 reports/classes/testcases, 0 seconds): the five JVM shards reused exact-fingerprint v10 green passes, so no fresh JUnit XML was generated; Android lint likewise reused an exact successful pass and produced no lint report. The aggregate timing job correctly reports no timing data. Preflight artifact [17936428122](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52010762126/artifacts/17936428122) reports `ok: true`, 37 JVM sources and the shard source counts above. Artifact digests: timing `62cc230f67611cdcecc1a692aa5fcc23054eafc2ff80084cadfc6774f5b24fdc`; preflight `61d019937878aa988246b71199d0b6b0b69a96e598d42e4818be5e2a1091a971`. Both expire 2027-01-09.
- All nine job logs were fetched. No test/build failures were found. Non-blocking warnings include Node.js 20 action deprecation and dependency `punycode` / `url.parse()` deprecations. Main was verified at `96899b29f8e4cc5ee58d05c50c29e189772de4bf` before this register-only reconciliation; no other main workflow was queued or active at that point. This register commit will trigger another Branch CI; preserve it and refresh before any further main modification.
- PR #82 — merged as `e8c0b8b7026fb6f0799cf61ff2ee7651bf953336`; exact PR head `0dfb48556aadf750ae911c584f6e1d63771cbfcd`. Exact-head Branch CI [52011477925](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52011477925) and Android 14 instrumentation [52011477937](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52011477937) passed before squash merge. Post-merge main verification is recorded below.
- PR #83 — open, exact head `b91c48f6255fa644562c9615f335977f481a5128`; Branch CI [51994009306](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51994009306) and Android 14 [51994009337](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51994009337) both passed. Physical Shizuku validation on HONOR GFY-LX2 remains outstanding; do not claim device compatibility.
- PR #84 — open, exact head `e1c52e2437df2b9e98683f7e39f0cd889c1343fb`; Branch CI [52006129828](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52006129828) and Android 14 [52006129838](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52006129838) both passed. User-requested JUnit shard assignment/timing-profile analysis remains an outstanding engineering task; do not merge this PR without explicit instruction.
- PRs #77, #78, #80 and #81 remain open; their latest exact-head Branch CI and Android instrumentation runs all passed: #77 [51969460939](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969460939) / [51969460996](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969460996), #78 [51969722399](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969722399) / [51969722330](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969722330), #80 [51969965836](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969965836) / [51969965770](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51969965770), #81 [51970181818](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51970181818) / [51970181804](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51970181804). Recheck exact heads and mergeability against current main before integration.
- PR #69 remains open on head `7c43753e87e1bcfec79e7d8d28e0747ee5536971`, but no workflow runs are associated with that exact head. Its old run history does not verify this head. Treat it as stale/blocked; PR #83 is the maintained Shizuku integration path. PR #73 remains stacked on #69 and is consequently blocked pending deliberate retargeting.
- PR #68 and #61 are older duplicate Automation Studio dispatch lines now superseded by the merged PR #76 integration; PR #64 is a duplicate of the already integrated observation-consent guard. Review for closure/archival rather than merging duplicate history.
- The remaining open PR inventory includes older stacked development batches and drafts (#62, #32–#30, #29–#18, #17–#15, #13, #11, #10, #9, #8, #7, #6, #5, #4, #3 and #1) whose base branches are not all main. They require ancestry/stack reconciliation before they can be considered integration-ready.
- No APK release or physical HONOR GFY-LX2 validation is established by hosted emulator CI.

## Verified score

**54/100 verified points (54%).** The +2 Engine / Flow adjustment reflects PR #76's newly integrated approved, journalled Automation Studio dispatch after both post-merge main workflows passed. CI-only changes do not add product points.

| Category | Verified points | Evidence / limitation |
|---|---:|---|
| Core / DB | 12/20 | Room-backed execution journal, additive migration path, persisted terminal states and interrupted-run recovery are integrated and verified. |
| Engine / Flow | 15/25 | Native graph runtime plus tested admission/dispatch boundary, explicit approval, trigger gates, cooldown, concurrency and capability checks. PR #76 approved journalled Automation Studio dispatch is integrated on main and passed post-merge Branch CI plus Android 14 instrumentation. |
| AI / Observe | 10/20 | Opt-in observation now scores repeated transitions using support and specificity, exposes LOW/MEDIUM/HIGH evidence tiers and provenance summaries in proposal UI; deterministic tiers are not calibrated intent probabilities. Full observation-to-approved-execution journey remains incomplete. |
| Interop (.flo / MacroDroid / Shizuku) | 6/15 | Bounded .flo parsing, conservative translation and unknown-source preservation; complete format decoding/export and full MacroDroid/Shizuku compatibility remain incomplete. |
| UI / UX | 6/10 | Automation Studio graph editing, validation, sandbox execution and dashboard run history are integrated; device UX/performance validation remains outstanding. |
| CI / Tests / APK | 5/10 | JVM/Gradle, lint, branch verdict and Android 14 instrumentation are verified for integrated features. Full release gate and production APK are not verified. |

Partial-category scoring remains capped at half its category weight. No release APK or physical HONOR device validation is claimed.

## 2026-12-26 — PR #76 merged: Automation Studio journalled dispatch

- PR #76: https://github.com/MAINO1337/MAIN-EVOLVE/pull/76
- Exact PR head: `06ed467305cbe8d100bc0a2d3e49601b08a6a103`; squash merge commit and resulting main SHA: `d977b858542b3e849980ef95f2908da623f909af`.
- Integrated the approved manual-dispatch path with durable execution journal, interrupted-run recovery barrier and terminal-state recording. Manual DRAFT invocation remains explicit; automatic dispatch remains approval-gated; archived flows and failed journal admission fail closed. Cancellation is persisted before cancellation propagates.
- No Room schema migration was required.
- Post-merge main Branch CI [52009037081](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037081): **passed**, all nine jobs successful.
- Post-merge main Android 14 instrumentation [52009037096](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/52009037096): **passed**. Full-main job 160806884425 completed successfully; uploaded artifact 17936071300 records 14/14 tests passed with zero failures, errors or skips.
- Awarded +2 verified Engine / Flow points after integration and post-merge verification (13/25 → 15/25); total verified product score 54/100.
- No release APK or physical HONOR GFY-LX2 validation is claimed.

## 2026-12-26 — PR #69 current-head status (supersedes historical attempt-4 snapshot)

- PR #69 remains open on current head `7c43753e87e1bcfec79e7d8d28e0747ee5536971`.
- No Branch CI or Android instrumentation workflow run is associated with this exact current head. Earlier run 51860200388 / attempt 4 and its job IDs refer to an older PR revision and are historical only; they are not a current verification result.
- Do not merge or treat the historical cancelled/in-progress jobs as verification. PR #83 is the maintained Shizuku device-control integration path; #69 requires deliberate archival or reconciliation, not another speculative retry.
- PR #73 is stacked on PR #69 and remains blocked until its base strategy is deliberately resolved.

## 2026-12-26 — PR #69 historical Gradle/JVM cancellation and failure root-cause audit

- Audited all 84 Actions runs associated with PR #69: 39 Branch CI runs, 39 PR Android instrumentation runs, and 6 Actions backlog-drain runs. Branch CI outcomes at audit time: **32 cancelled, 3 failed, 3 passed, 1 still in progress**. The cancellations and failures are not one underlying Gradle defect.
- **Cancellation root cause (confirmed):** the original base-branch `.github/workflows/branch-ci.yml` used a concurrency group keyed by PR number and `cancel-in-progress: true`. Rapid commits to PR #69 repeatedly superseded and cancelled earlier verification runs. The first observed cancellation is Branch CI run [51827707852](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51827707852), created 2026-12-25 18:15:42Z; its engine job reached Gradle/KSP and then logged GitHub's `The operation was canceled.`, not a Gradle exception or failed assertion. All 32 cancelled Branch CI runs in this PR history predate the base-branch correction.
- **Cancellation remediation is now on main:** PR #72 merged as commit `dee225502f1532f770f662b4a60634ae6c3782da` at 2026-12-26 00:08:15Z with message `fix(ci): preserve independent PR verification runs`. Current main's branch CI and PR instrumentation workflows use per-run concurrency groups (`github.run_id`) and `cancel-in-progress: false`. This removes the latest-wins cancellation mechanism for future runs; old cancelled history remains historical and is not evidence of current test failures.
- **First genuine Gradle failure — AIDL contract:** Branch CI run [51830101363](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51830101363), on commit `da733741d83cdb9f5ee1fa39bf5360de3af76792`, failed debug and release AIDL compilation. The compiler reported `IDeviceControlService.aidl:11.9-17: You must either assign id's to all methods or to none of them.` The defect entered when commit `023f6021ba1dcf59a8719d961e35a3deaa224fd5` enabled AIDL while the interface assigned a transaction ID only to `destroy()`. Fixed by `92b3232a9728c6445a5c544a90b2756d71d50d6b`, which assigned IDs to every method; `d84fd1c3f4a6339d366191d6562712390e177be8` then restored Shizuku's reserved destroy transaction ID.
- **Second genuine Gradle failure — Kotlin API typo:** Branch CI run [51832496522](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51832496522) failed `:app:compileDebugKotlin` and `:app:compileReleaseKotlin`. `DeviceControlUserService.kt:31` called nonexistent `Os.getcon()`, producing an unresolved reference and type-inference errors. Fixed in commit `b0da74fc53cc899673936fce644143247dabc9d5` by reading the SELinux context from `/proc/self/attr/current` with a safe `unknown` fallback.
- **Third genuine CI failure — shard coverage guard:** Branch CI run [51847802561](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51847802561) failed all five JVM shard jobs before test execution. `validate-jvm-test-shards.sh` rejected `com.maino.evolve.compat` in `AndroidRestrictionPatchPolicyTest.kt` as an unassigned package. Fixed in commit `476391e1b1702e4660d4f27c3aa701572bc54498` by adding `com.maino.evolve.compat` and its subpackages to the shard coverage allow-list.
- **Current source verification:** PR #69 head `a6a077deac139e5587fea63f65da8e3793f10dd4` contains the all-method AIDL transaction IDs, the safe SELinux context reader, and the compat package in the shard validator. These historical source defects are corrected in the current PR head.
- **Conclusion:** repeated cancellations were caused by workflow concurrency policy; the actual Gradle failures were successive defects introduced with the Shizuku UserService/AIDL work and a later shard-coverage omission. They were not a recurring Gradle daemon/cache instability. No product points awarded. This audit made no source-code change, did not cancel or rerun any job, and did not alter PR #69's head.

## 2026-12-26 — PR #70 merged: sequence evidence specificity and proposal provenance

- PR #70: https://github.com/MAINO1337/MAIN-EVOLVE/pull/70
- Exact tested PR head: `0c6c6b8cd2e6a80e6c4dbdcaa7e5a86549a8f336`; squash merge / current main SHA: `89e872385d0595d7d123fc2aa93d3232a18566f3`.
- Adds repeat-support × transition-specificity evidence scoring, explicit LOW/MEDIUM/HIGH tiers, valid-transition denominators and human-readable evidence summaries.
- Carries the evidence tier and summary into draft opportunities and dashboard UI. The score is explicitly an evidence heuristic, not a calibrated probability or proof of intent; proposals remain non-executing.
- JVM tests cover focused versus noisy histories, high-evidence recurrence and proposal evidence provenance.
- Exact PR Branch CI [51860570888](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51860570888) and Android 14 instrumentation [51860570890](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51860570890) passed.
- Post-merge main Branch CI [51872153511](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51872153511) passed all five JVM shards, Android lint and aggregate verdict. Main Android 14 full-main instrumentation [51872153466](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51872153466) passed.
- Awarded +2 verified product points to AI / Observe (8/20 → 10/20). No DB migration, APK or physical HONOR GFY-LX2 validation is claimed.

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

## 2026-12-25 — PR #65 merged: aggressive CI feedback acceleration

- PR #65: https://github.com/MAINO1337/MAIN-EVOLVE/pull/65
- Exact tested PR head: `e22d0b5b745cc5971ab90d130cf6ef73b6d84559`.
- Squash merge commit / new main SHA: `eee0efe36661d9cca09c8288bb7d7c83e273fcda`.
- PR Branch CI [51816452493](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51816452493): all five JVM shards, Android lint and branch verdict passed.
- PR Android 14 instrumentation [51816452446](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51816452446): full suite passed, 14/14 tests.
- Post-merge main Branch CI [51816885523](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51816885523): all five JVM shards, Android lint and branch verdict passed.
- Post-merge main full instrumentation [51816885543](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51816885543): full-main gate passed, 14/14 tests.
- Measured Android instrumentation step reduced from **12m 44s to 2m 20s (81.7% faster)** on the final tested PR head. Emulator boot fell from 301 seconds to 27 seconds after enabling hosted-runner KVM; the connected instrumentation Gradle task fell from 6m 40s to 1m 8s.
- AVD snapshot caching was benchmarked and removed: cached-snapshot launch took about 68 seconds versus a 27-second KVM cold boot and did not improve total verification time.
- JVM verification now runs five independently reported shards: automation, data, engine, observer/terminal and release-variant unit tests. Android lint is separate. Failed instrumentation classes are retried individually on the already-booted emulator.
- PR Android instrumentation is change-aware: data and UI changes run their corresponding test packages; automation/engine/observer/JVM-only changes skip emulator startup; ambiguous or platform/build/workflow changes run the full suite. Main code/config pushes use a separate full-main pass key and run the complete instrumentation suite; docs-only pushes do not start emulator verification.
- The manual all-branches audit remains available. Its summary now aggregates all five JVM shards per branch and blocks its downstream artifact step on any missing or failed shard, instrumentation or lint result. Aggregation logic was locally exercised; the manual all-branches workflow itself was not dispatched in this batch.
- No JVM test suite was removed; release-variant unit tests remain. No release APK was produced and no physical HONOR GFY-LX2 validation is claimed.
- This is CI/process acceleration only. Per the scoring policy, no product points are awarded; verified product score remains **50/100**.
- PR #61, #62 and #64 remain open and are based on the previous main SHA `2443d1e23a34ed01793018fed487a4581c85e152`; they are behind current main. Rebase PR #61 first, then rebase/retarget dependent PR #62; rebase PR #64 independently.

## 2026-12-25 — PR #66 merged: stable reusable-pass fingerprints

- PR #66: https://github.com/MAINO1337/MAIN-EVOLVE/pull/66
- Exact tested PR head: `120e04a53dec46317ef18956c37902e42ef99bb4`.
- Squash merge commit / main SHA: `b7a16e291551a8a69c749717bf97ff56be70682a`.
- PR Branch CI [51817949266](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51817949266): all five JVM shards, release-variant unit tests, Android lint and aggregate verdict passed.
- PR Android instrumentation [51817949262](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51817949262): full suite passed, 14/14 tests.
- Stable tracked-source fingerprint `50b468b061f6869a08100ddae403fb92196da7ea19b178a3f3fe8d1e40733336` was identical at pass lookup and post-test recording for JVM data, lint and Android instrumentation. Generated `app/build` outputs no longer invalidate the pass key.
- Post-merge main Branch CI [51818254427](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51818254427): all five JVM shards and Android lint reused their successful PR results. Java setup, Gradle setup, test execution and lint execution were skipped.
- Post-merge main full-main instrumentation [51818254399](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51818254399): full gate passed, 14/14 tests; emulator boot 24.2 seconds and instrumentation Gradle task 24 seconds.
- Older branches without the fingerprint helper use the inline tracked-file fallback; the manual all-branches audit remains compatible.
- This confirms both selective test execution and stable cross-commit pass reuse. No tests were removed or weakened.
- CI-only changes: verified product score remains **50/100**. No release APK or physical-device validation is claimed.

## Remaining release blockers and next priorities

1. Verify and integrate PR #68 (journalled Automation Studio dispatch) against current main; resolve PR #69's stale exact-head CI and Shizuku gate independently. PR #73 is a CI-ledger repair stacked on PR #69 and needs its own exact-head CI plus a successful fresh backlog-drain run before merge.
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

## 2026-12-24 — Verified product score after journal and dispatch merges

- PR #57 post-merge main Branch CI passed for merge SHA `47b9dfdeff29d2aa1c38199ee6daed0aff3aa43f`: run [51646113176](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51646113176).
- PR #60 post-merge main Branch CI passed for merge SHA `ebfb58b1417d568834b6d94e0527c7a7a827164a`: run [51646194833](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51646194833).
- Main Branch CI passed for progress-register main SHA `b9315cb1e243247d47a17c5ca758991b3de340a2`: run [51646215619](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51646215619).
- Exact-head PR #57 and PR #60 checks passed, including JVM/Gradle, Android lint and Android 14 emulator instrumentation.
- PR #59 closed as superseded by PR #60; no unique functionality was discarded and duplicate admission-policy implementation was avoided.
- Verified score updated to **50/100**:
  - Core/DB 12/20 — Room-backed run journal, migration path, interrupted-run recovery.
  - Engine/Flow 13/25 — tested admission policy, dispatch boundary, concurrency/cooldown protections.
  - AI/Observe 8/20.
  - Interop 6/15.
  - UI/UX 6/10 — run history surfaced in dashboard.
  - CI/Tests/APK 5/10.
- The 5-point increase counts only the merged and passing journal, dispatcher foundation and dashboard history. It does not count unmerged follow-on work.

## 2026-12-24 — PR #61: wire approved dispatcher into Automation Studio and journal

- PR #61: https://github.com/MAINO1337/MAIN-EVOLVE/pull/61
- Branch: `feature/dispatch-journal-ui-integration`; latest head `9331f694bd5f60d26833cac8c023f6a8dadd4f43`.
- Routes the actual Automation Studio manual-run callback through `ApprovedWorkflowDispatcher`; removes the direct UI call to `AutomationFlowRuntime.execute`.
- Adds a small engine-level journal interface backed by the existing Room `WorkflowRunJournal`, persisting RUNNING before runtime and COMPLETED/BLOCKED/CANCELLED afterward. Journal-start failure fails closed; cancellation terminal update uses NonCancellable.
- Explicit manual Run action is treated as current per-run confirmation for DRAFT manual/imported flows. Automatic dispatch still requires APPROVED lifecycle, enabled/matched trigger and current approval; ARCHIVED workflows are denied even manually.
- Adds tests for DRAFT manual vs automatic admission, journal start/completion and cancellation, plus archived-workflow rejection.
- Earlier intermediate commits failed compilation because nullable `WorkflowExecutionJournal?` was dereferenced inside terminal-handler lambdas. Root cause fixed using null-safe calls in commit `9331f694bd5f60d26833cac8c023f6a8dadd4f43`; earlier failures remain in Actions history.
- Exact-head Branch CI [51646969073](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51646969073) and Android 14 instrumentation [51646976973](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51646976973) were running when recorded.
- PR #61 is not merged and earns no points until exact-head checks pass, merge occurs and post-merge main CI passes.
- Current verified score remains 50/100. No APK produced; no physical HONOR GFY-LX2 validation performed.


## 2026-12-25 — PR #63 merged: CI coalescing and exact-pass reuse

- PR #63: https://github.com/MAINO1337/MAIN-EVOLVE/pull/63
- Exact tested PR head: `ac2d7bb8247c96023d03defe02eb20bfa70faea3`.
- Squash merge succeeded; new main SHA: `539e328252f4f4eb4914476ee581251d83bf12dc`.
- Branch CI run [51654141668](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51654141668): JVM/Gradle, Android lint and branch verdict all passed.
- Android 14 instrumentation run [51654141686](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51654141686): passed on the exact PR head.
- Consolidated feature-branch verification to PR-level updates and main pushes; coalesces superseded PR runs; shares exact source/config-fingerprinted JVM and lint passes with major verification; adds a separate exact-fingerprint PR instrumentation pass ledger. Lookup failures execute the full suite. No tests or assertions were removed or weakened.
- Post-merge main Branch CI run [51718981416](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51718981416) was queued at register update time; do not record as passed until completed. The Actions inventory workflow [51718981429](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51718981429) was also queued.
- This is CI/process efficiency work, not a product feature; verified product score remains 50/100.
- PR #61 and PR #62 remain unmerged. PR #61's previous JVM job was cancelled, so its prior overall branch verdict is not green. PR #62 remains stacked/draft and requires rebasing/retargeting and exact-head verification.
- No APK produced; no physical HONOR GFY-LX2 validation performed.


## 2026-12-25 — PR #67 merged: observation consent restart guard

- PR #67: https://github.com/MAINO1337/MAIN-EVOLVE/pull/67
- Exact tested PR head: `8eb21462e686adddad33129ad7eb822267eed630`.
- Scope: 3 files; 45 additions; no schema change.
- Branch CI [51823565129](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51823565129): all five JVM shards, Android lint, and branch verification verdict passed.
- Android 14 instrumentation [51823564988](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51823564988): passed.
- The service now requires persisted observation consent for explicit starts and Android sticky restarts; unknown actions are rejected. Stop handling remains intact.
- Squash merge succeeded. Merge commit / new main SHA: `b02b45846f40887fe2c6f335ae9ae9f44247d8b8`.
- Product score remains 50/100 pending post-merge CI verification and score-category reconciliation; no points are awarded merely for merging.
- PR #64 is a stale duplicate of this change based on old main and must not be merged separately.
- No release APK or physical HONOR GFY-LX2 validation is claimed.

 
## 2026-12-26 — CI early-failure detection and shard watchdog

- Added per-test JUnit lifecycle logging (STARTED, PASSED, SKIPPED, FAILED) with full failure details, streamed through Gradle's plain console output.
- Added a Python process watchdog around each JVM/Gradle shard. It terminates a silent child after **5 minutes without child output**, warns at one-minute intervals without resetting the inactivity clock, and escalates from SIGTERM to SIGKILL after the configured grace period.
- Added a separate **15-minute absolute shard runtime ceiling** and reduced the JVM shard job's final GitHub Actions safety timeout from 40 to **20 minutes**. Existing successful main-branch Engine and release unit-test tasks completed in approximately 32s and 51s respectively in run [51872153511](https://github.com/MAINO1337/MAIN-EVOLVE/actions/runs/51872153511), leaving substantial headroom.
- Added watchdog regression tests for successful output streaming, preserved Gradle exit codes, inactivity timeout, absolute runtime timeout despite continuing output, and external runner cancellation. CI executes these tests before running each non-reused shard.
- Added explicit diagnostic classifications for inactivity timeout, absolute shard timeout, Gradle/test failure, and external cancellation. The workflow's per-run concurrency isolation remains unchanged; active jobs are not cancelled or rerun by this change.
- This is CI observability/reliability work, not a product feature. Product score remains **52/100**; no APK or physical HONOR GFY-LX2 validation is claimed. Exact-head workflow verification is pending until the new branch CI completes.

### Follow-up correction — prevent watchdog false positives on long tests

- Historical PR #69 Engine and release Gradle jobs were stopped at the 40-minute job ceiling. The original PR #74 proposal's 15-minute shard cap and unconditional 5-minute output silence rule would have terminated legitimate long-running tests earlier; those settings are superseded before merge.
- Watchdog now distinguishes idle Gradle from an active JUnit test using fully qualified JUnit class/method STARTED/PASSED/FAILED/SKIPPED lifecycle events, explicitly excluding Gradle task status lines. Five-minute inactivity applies only when no test is active; an active test receives a separate 50-minute ceiling.
- Increased the shard runtime ceiling to 60 minutes and the JVM job's final timeout to 75 minutes. This exceeds the observed 40-minute cutoff while retaining bounded failure detection.
- Added regression coverage proving a test can run longer than the idle threshold without being killed, while a genuinely stuck active test is still terminated by its own timeout.
- PR #69's already-running Engine job is left untouched; these changes apply to future runs once integrated. 


## 2026-12-26 — Smart CI fault detection, recovery and test diagnostics

- Added a fast preflight job before Gradle and lint. It checks AIDL generation configuration, generated Binder imports, and JVM test package-to-shard assignment. It is designed to catch configuration defects such as missing `buildFeatures.aidl = true` before multiple Gradle shards launch.
- Added structured Gradle failure classification for dependency transport, daemon crashes, OOM, AIDL/Kotlin/Java compilation, JUnit failures, SDK/toolchain failures, watchdog timeouts and external cancellation.
- Added bounded recovery: one `--refresh-dependencies` retry for transient repository transport failures, or one clean single-worker retry after a non-OOM daemon crash. Total recovery budget is 65 minutes, below the 75-minute job ceiling.
- Deterministic compiler/test failures, OOM, watchdog timeouts and external cancellations are never blindly retried. Up to ten failed JUnit selectors may be replayed once for diagnosis only; a replay pass does not turn the original failed job green or write the pass ledger.
- Each shard retains attempt logs, per-attempt JSON classifications, retry decisions, final recovery report and JUnit XML under `app/build/ci-diagnostics/`.
- Added a JUnit duration profiler that deduplicates debug/release test reports and uses longest-processing-time balancing to recommend package shard counts and class assignments. Recommendations are measured, not automatically applied; this avoids speculative concurrency increases.
- Added 30 passing Python regression tests covering preflight, failure classification, retry eligibility, recovery orchestration, selective JUnit replay, duration parsing and LPT shard balancing; the existing watchdog tests also run in the preflight suite.
- Bumped the JVM pass-ledger contract from v9 to v10 so previous runner/runtime passes cannot be reused as verification of the new strategy.
- CI/process reliability only; verified product score remains **52/100**. Exact-head Branch CI run 51929155154 and Android 14 instrumentation run 51929155153 both passed for commit fc976b5241cc0e3a7a4bace6fcdb157d62784c0f; PR #75 was squash-merged as 78a1b4f0db528f7ece01b7a5004a90dd5e249f61.
- No active PR #69 job was modified, cancelled or rerun.
