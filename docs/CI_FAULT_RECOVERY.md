# MAINO EVOLVE CI fault detection and recovery

A fast dependency-free preflight checks AIDL generation, generated Binder imports and JVM test shard assignment before Gradle work.

## Recovery policy

| Failure | Action | Reason |
| --- | --- | --- |
| Transient dependency transport (DNS, timeout, HTTP 429/5xx) | One `--refresh-dependencies` retry | Only clear transport failures are retried. |
| Missing dependency/version/variant | No retry | Repair coordinates, repositories or variant configuration. |
| Gradle daemon crash without OOM | Stop daemon; retry once with `--no-daemon --max-workers=1` | Clears stale daemon state and reduces pressure. |
| Kotlin/Java/AIDL compile failure | No retry | Unchanged source cannot repair deterministic compiler defects. |
| JUnit assertion/error | Replay up to ten failed selectors once for diagnosis; original verdict remains failed | Distinguishes reproducible errors from possible flakes without false green. |
| OOM, watchdog timeout, external cancellation | No automatic retry | Requires resource, hang or workflow-owner investigation. |

The watchdog retains five-minute idle detection only when no JUnit test is active, a 50-minute per-test limit and a 60-minute shard limit. The total recovery budget is 65 minutes, below the 75-minute job ceiling.

Each shard uploads streamed attempt logs, JSON classifications, retry decisions and JUnit XML from `app/build/ci-diagnostics/`. Failed-test replay is diagnostic only and never writes a successful pass-ledger entry.

Integrity rules: only exact successful fingerprints are reusable; cancellation is never a test failure or pass; deterministic failures are never hidden by a retry; active workflow runs remain independent with `cancel-in-progress: false`.


## Duration-aware scheduling

The branch summary downloads each JVM shard's JUnit XML, deduplicates the same test when debug and release reports overlap, and computes per-class durations. A longest-processing-time (LPT) bin-packer recommends class partitions for packages whose measured runtime exceeds the ten-minute target, capped at four shards. This profile is diagnostic guidance; it does not silently rewrite the shard matrix or raise runner concurrency without evidence.
