# MAINO EVOLVE — A-to-Z Remediation Plan

**Repository:** `MAINO1337/MAIN-EVOLVE`  
**Baseline date:** 2026-12-28 (SAST)  
**Baseline main:** `4478561047520dc1aaa75de2518c05c6cbc09fe7`  
**Baseline PR #83 branch:** `port/shizuku-device-control-main-20261226`  
**Baseline PR #83 HEAD:** `8dacbdd45ca13441ffc28c2962f7cd068ff6d5a1`  
**Base relationship:** 72 commits ahead, 0 behind; 31 changed files; PR remains open and unmerged.  
**Execution policy:** sequential phase gates; exact-HEAD CI required before the next phase; atomic conventional commits; push each phase; no merge without explicit user approval.

## Non-negotiable invariants

- Preserve Room database version 6 and migration chain 1→2→3→4→5→6.
- Preserve local-first operation; no cloud backend or cloud data path.
- Preserve the sandbox safety model and all existing execution/approval boundaries.
- Preserve the fixed-method Shizuku AIDL allow-list. Do not widen Shizuku, Rish, shell, or Binder capabilities.
- Preserve application ID/package `com.maino.evolve` and `minSdk 29`.
- Do not add permissions without a justified PR description. Do not commit secrets, signing material, or API keys.
- No placeholders, TODOs, fake data, dead UI, fake success, unexplained skips, or weakened assertions.
- Keep current dependency versions in Phase 2. Any later version change requires compatibility evidence, its own commit, and CI proof.
- Phase 1 merge recommendation is advisory only. PR #83 must not be merged without explicit approval.

## Phase checklist

### Phase 0 — Baseline lock
- [x] Re-fetch and record main and PR #83 HEADs.
- [x] Record open PR inventory and PR #83 ancestry/size.
- [x] Record exact-head Branch CI and Android instrumentation status.
- [x] Record dependency/tool versions, manifest permissions, Room version and migrations.
- [x] Record the current absence of checked-in Room schema snapshots (Room schema export is configured; no `app/schemas/**` files exist at the audited tree).
- [x] Create this remediation plan.
- [ ] Refresh `PROGRESS.md` with this verified baseline.
- [ ] Phase 0 gate: documentation commits pushed and Branch CI green on the resulting exact HEAD.

### Phase 1 — Repair PR #83 and obtain exact-head green
- [ ] Diagnose Android 14 instrumentation failure at the post-suite EVOLVE launcher invocation (exit 252); preserve complete command output, resolver state, process state and logcat evidence.
- [ ] Fix the root cause, not merely retry, suppress, or ignore the failure.
- [ ] Prove installation, real Manager-mediated permission grant, production UserService Binder bind/unbind, official Manager revocation, denied state, Binder/server survival, fresh-process fail-closed fallback, official re-grant and Binder recovery.
- [ ] Account for all 28+ instrumentation tests and all seven Shizuku integration tests; zero unexplained skips.
- [ ] Preserve original failure evidence and publish complete JUnit XML, logcat, package state and lifecycle evidence.
- [ ] Obtain Branch CI and Android 14 instrumentation success on the same exact PR HEAD.
- [ ] Review the 72-commit PR stack and recommend merge versus split using commit/file overlap, dependency ordering, reviewability and CI evidence.
- [ ] Do not merge without explicit approval.

### Phase 2 — Dependency and build foundation
- [ ] Add `gradle/libs.versions.toml` and move all plugin/library versions into the catalog without changing versions.
- [ ] Add explicit `kotlinx-coroutines-android` if the current source/runtime usage requires it.
- [ ] Add Gradle dependency locking and dependency verification metadata.
- [ ] Add Renovate or Dependabot configuration.
- [ ] Pin GitHub Actions to immutable commit SHAs.
- [ ] Verify exact-head CI; no upgrades in this phase.

### Phase 3 — Toolchain upgrade
- [ ] Research a mutually compatible stable Gradle/AGP/Kotlin/KSP/Compose BOM/Room matrix.
- [ ] Upgrade one compatibility step per atomic commit; run CI after every step.
- [ ] Change compile/target SDK only with documented compatibility necessity.
- [ ] Maintain `docs/TOOLCHAIN.md`; revert any step that breaks a required gate.

### Phase 4 — Architecture
- [ ] Refactor incrementally to Compose UI → screen ViewModels/StateFlow → use cases → repositories → Room/DataStore/engines/Shizuku AIDL.
- [ ] Select and justify Koin versus Hilt based on existing graph, lifecycle and test requirements.
- [ ] Add lifecycle ViewModel Compose, Navigation Compose and DataStore.
- [ ] Move state, permission handling, import/export and feature wiring out of MainActivity one screen at a time.
- [ ] Keep behavior unchanged and add screen-level tests; MainActivity ends as theme/DI/NavHost host.

### Phase 5 — UI system
- [ ] Centralize theme tokens under `ui/theme/`.
- [ ] Preserve dark identity: background `#080D12`, surface `#101820`, primary `#39D5C8`, secondary `#64B5F6`.
- [ ] Remove hardcoded colors and dimensions from EvolveDashboard, AutomationStudio and MainActivity.
- [ ] Add/justify icon strategy; verify adaptive layouts, accessibility descriptions, touch targets and font scaling.

### Phase 6 — Code quality and interchange
- [ ] Add ktlint, Detekt and Android Lint as CI gates, with `.editorconfig`.
- [ ] Fix violations in isolated commits; avoid unrelated mass formatting.
- [ ] Add kotlinx-serialization for typed/versioned JSON interchange.
- [ ] Migrate MAINO JSON with backward-compatibility tests; retain org.json only where proven necessary.

### Phase 7 — Security and privacy
- [ ] Reconcile README, ARCHITECTURE and SAFETY_AND_DATA with actual code paths and permission requirements.
- [ ] Audit Usage Access, Shizuku, special-use foreground service and all manifest permissions.
- [ ] Investigate INTERNET permission; remove only if source/runtime evidence proves no required path.
- [ ] Harden Rish provenance/authenticity, explicit capability policy, exact-command/risk confirmation, Room audit trail and deny-by-default policy without broadening capability.
- [ ] Review exported components, ShizukuProvider, backup=false and release R8 rules.
- [ ] Add `docs/THREAT_MODEL.md`.

### Phase 8 — Testing power-up
- [ ] Add MockK, Turbine and Robolectric only where they improve isolation or replace slow/flaky emulator coverage.
- [ ] Add unit tests for ViewModels, use cases, repositories, serialization and safety policies.
- [ ] Add critical Compose UI tests and Room migration tests for every supported schema transition.
- [ ] Preserve sharding, pass-ledger and watchdog; add coverage reporting.
- [ ] No test deletion to obtain green CI without written, evidence-based justification.

### Phase 9 — Performance and background execution
- [ ] Use WorkManager for deferrable jobs; reserve foreground service for user-visible observation.
- [ ] Audit Doze/battery behavior, dispatchers, Flow collection and recomposition.
- [ ] Add Macrobenchmark/Baseline Profile only when measurable benefit is demonstrated; LeakCanary debug-only.
- [ ] Record startup time, memory and APK size before/after.

### Phase 10 — Release pipeline
- [ ] Add release build type with R8 minification/resource shrinking.
- [ ] Configure signing exclusively through GitHub Secrets/environment; never commit keystores/passwords.
- [ ] Define versionCode/versionName strategy.
- [ ] Add release workflow producing signed APK/AAB, SHA-256 checksum, changelog and retained mapping file.
- [ ] Add `docs/RELEASE.md` and HONOR GFY-LX2 Android 14 physical acceptance checklist.
- [ ] Explicitly distinguish emulator evidence from physical-phone-only acceptance.

## Baseline evidence — 2026-12-28

| Item | Verified state |
|---|---|
| Repository | Public; GitHub integration has read/write permission |
| Main | `4478561047520dc1aaa75de2518c05c6cbc09fe7` |
| PR #83 | Open, not merged; branch HEAD `8dacbdd45ca13441ffc28c2962f7cd068ff6d5a1` |
| PR #83 ancestry | 72 commits ahead, 0 behind main |
| PR #83 diff | 31 files; 2,027 additions; 11 deletions |
| Open PR inventory | 59 open PRs at baseline query time |
| Main Branch CI | Run 52074286357, completed/success, exact main SHA |
| Main Android instrumentation | Run 52074286345, completed/success, exact main SHA |
| PR #83 Branch CI | Run 52375153449, completed/success, exact PR HEAD |
| PR #83 Android instrumentation | Run 52375153438, completed/failure, exact PR HEAD |
| Android instrumentation job | Run 52375153438; failing job 162001282908 |
| Test result artifact | Artifact 18081569546; SHA-256 `242fc05439605e0f51480b424574f6bd203bfb357d03177e8a33c7afd77fd161` |
| Android test count | JUnit XML: 28 tests, 0 failures, 0 errors, 0 skipped |
| Shizuku integration subset | 7/7 passed, zero skips; real Manager UI grant and production Binder tests present |
| Failure location | After Gradle BUILD SUCCESSFUL and test report validation; host script then invokes EVOLVE through `adb shell monkey`, which returns exit 252 |
| Failure evidence gap | Launcher stdout is redirected to `/dev/null`; `set -e` aborts before lifecycle tests and before the script's general failure diagnostics |
| Lifecycle proof | Official Manager revocation/re-grant, fresh-process fallback and post-regrant Binder recovery are NOT proven by this run |
| Shizuku server | Process remained present in post-test process snapshot; EVOLVE UserService process was present. No EVOLVE main-process entry was recorded in that snapshot |
| Package | `com.maino.evolve`; minSdk 29; compileSdk 35; targetSdk 35 |
| Toolchain | Gradle wrapper 8.9; AGP 8.7.3; Kotlin 2.0.21; KSP 2.0.21-1.0.28; Room 2.7.2; Java 17 |
| Compose BOM | 2024.12.01 |
| Shizuku libraries | API/provider 13.1.5; official CI Manager APK 13.6.0 with pinned APK and signer hashes |
| Other dependencies | Core KTX 1.15.0; Activity Compose 1.9.3; Lifecycle 2.8.7; Material3 via BOM; coroutines Android artifact not explicitly declared |
| Manifest permissions | INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, PACKAGE_USAGE_STATS, Shizuku API_V23 |
| Manifest controls | `allowBackup=false`; exported ShizukuProvider guarded by INTERACT_ACROSS_USERS_FULL; MainActivity exported launcher; observation service non-exported specialUse |
| Room | Database version 6; migrations 1→2, 2→3, 3→4, 4→5, 5→6; schema export configured but no checked-in schema snapshots found in the audited tree |
| Architecture baseline | MainActivity currently owns substantial state, permissions, imports/exports, Shizuku integration and runtime wiring; not yet the requested thin host |
| Branch protection | GitHub API reports main and PR branch unprotected; required status-check enforcement disabled |

## Phase gates and reporting

A phase is complete only when its checklist is satisfied, its changes are committed and pushed, and required CI is green on the exact resulting HEAD. A successful job on a parent commit does not satisfy the gate for a later commit. Preserve active workflow jobs; do not cancel/re-run them merely to refresh status.

After each phase report: phase; commit SHAs; changed files; tests and run IDs/results; proven facts; unproven facts; risks; next phase. If blocked, record the blocker, evidence and exact next action. Never represent missing evidence as success.
