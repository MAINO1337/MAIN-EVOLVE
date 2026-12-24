# MAINO EVOLVE — Accelerated Delivery Playbook

Status: active engineering policy
Applies to: all feature, repair, integration and release work
Constraints: free GitHub-native tooling; Android 14; HONOR GFY-LX2 target; offline-first; no paid automation services.

## Objective

Maximise verified product capability per engineering cycle, not raw commit count. A feature earns progress only after it is committed, integrated into `main`, and passes its applicable required checks. No schedule target overrides correctness, safety, privacy, data integrity or release gates.

## 1. Work selection: highest-leverage vertical slice first

At the start of each cycle:

1. Read the current progress register, main SHA, open PRs, and latest workflow results.
2. Identify the single critical-path blocker and the next two independent high-value capabilities.
3. Rank work by user-visible value, dependency leverage, risk reduction, and implementation cost.
4. Prefer end-to-end vertical slices over broad infrastructure-only work.
5. Reject cosmetic work, speculative abstractions, duplicate implementations, and scope that does not advance a defined product journey.

Priority order while the current runtime foundation is incomplete:

1. Durable run journal, interruption semantics and recovery visibility.
2. Scheduler admission, trigger evaluation and user-controlled cancellation.
3. Approved capability-provider contract with permission checks, audit records and fail-closed behavior.
4. Observation evidence → editable proposal → explicit approval → execution loop.
5. Lossless .flo decoding/round-trip diagnostics and documented MacroDroid interchange.
6. Phone-first UX, performance and accessibility hardening.

Re-evaluate this order when a verified dependency or blocker changes.

## 2. Parallel execution without integration debt

- Keep no more than three active implementation workstreams at once.
- Parallelise only work with clear file/API ownership and minimal shared-file overlap.
- Assign each workstream a bounded deliverable, acceptance tests, owner branch and integration dependency.
- Shared schema, runtime contracts and public interfaces are decided first; downstream work consumes those contracts.
- Do not create parallel branches that duplicate the same feature or edit the same central files without coordination.
- Integrate the smallest complete slice as soon as its contract and tests are stable; do not wait for a large-bang merge.

## 3. Batch cadence

Each development session uses short, outcome-driven batches:

- **Recon (small):** inspect only changed files, current blocker, relevant tests and recent CI. Do not repeat a full audit without evidence of drift.
- **Build (3–5 batches):** implement one independently reviewable capability per batch; each batch must include tests and a concise evidence note.
- **Integrate:** rebase/update against current main, inspect the complete diff, run focused tests, then open/update the PR.
- **Verify:** run all required PR checks, inspect test reports/logs, and resolve failures at their root cause.
- **Close the loop:** merge only when every required check is green; verify the merge SHA and post-merge CI; update `PROGRESS.md`.

A batch is complete only when its acceptance criteria are met. Time spent, lines changed and number of commits are not progress.

## 4. Test strategy: fast feedback, full release confidence

Use a test pyramid:

1. Fast static checks and focused JVM/unit tests after each relevant change.
2. Module-level Gradle checks and Android lint before integration.
3. Android 14 emulator instrumentation for changed user journeys, database migrations, process lifecycle and permission behavior.
4. Full required CI/security/release gate before merge or APK creation.

Rules:

- Never remove, skip, weaken, or rewrite a test merely to obtain a green run.
- Re-run only failed or cancelled jobs when the workflow supports it; preserve successful job evidence and historical failures.
- Treat infrastructure failures separately from product failures, but do not call either a pass.
- Inspect logs and uploaded reports before fixing a failing test.
- Do not merge with a required check pending, unavailable, skipped unexpectedly or inconclusive.
- After merge, verify the exact main commit and its required CI.

## 5. Engineering design rules that increase speed safely

- Define stable contracts before parallel implementation.
- Prefer additive, reversible database migrations; test upgrade paths and preserve existing user data.
- Keep runtime deterministic and bounded; cap loops, traces, retries, waits and resource use.
- Keep observation opt-in, foreground/consent-aware, minimised and locally processed wherever practical.
- Separate proposal generation from execution. Consequential actions require explicit approval and a verified capability provider.
- Unsupported, opaque or untrusted imported actions remain inert and visible; never silently translate them into executable behavior.
- Device actions fail closed when permissions, provider capability or runtime preconditions are absent.
- Keep the HONOR GFY-LX2 constraints in scope: modest RAM/storage, Android 14, battery impact and usable small-screen layouts.
- Avoid new dependencies unless the capability cannot be delivered reliably with the current stack.

## 6. PR and integration policy

Every PR must state:

- User problem and delivered vertical slice.
- Scope and explicit non-goals.
- Acceptance criteria and tests added/updated.
- Migration, permission, privacy and security impact.
- Known limitations and rollback/recovery behavior.

Before merge:

- Confirm the PR targets current `main`, has no unresolved conflict or review blocker, and its head SHA is unchanged.
- Inspect the complete diff and all required checks.
- Merge using the repository's authorised method only after all gates pass.
- Preserve feature branches, unrelated PRs and historical workflow records.

## 7. Progress accounting

Maintain `PROGRESS.md` after every verified integration. Record main SHA, PR/commit, exact workflow run IDs, test outcomes, limitations and next critical-path work.

The score is evidence-based:
- Only committed + merged + passing functionality earns full points.
- Partial or unverified work earns at most half of its category weight.
- Pending PRs, open branches, queued checks, plans and generated code that has not passed tests earn no integrated points.
- Do not promise a fixed percentage gain per session; report the actual verified delta.
- Keep APK/release status separate from feature completion.

## 8. Release discipline

No release APK until all required product journeys, database migrations, security/privacy checks, Android 14 instrumentation, release configuration and signing checks pass. A debug APK is never described as production-ready. Physical HONOR device validation must be explicitly recorded and cannot be inferred from emulator success.

## 9. Session report format

Every engineering session closes with:

1. Verified progress header and category breakdown.
2. Delivered implementation and changed behavior.
3. Branches, PRs, commits and merged main SHA.
4. Exact test/workflow results, including failures and cancellations.
5. Remaining blockers and the next highest-leverage slice.
6. Explicit statement on whether an APK was built and whether target-device validation occurred.

This playbook optimises for shorter feedback loops and earlier integration while preserving the project's strict verification gates.
