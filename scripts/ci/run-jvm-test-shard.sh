#!/usr/bin/env bash
set -euo pipefail
bash scripts/ci/validate-jvm-test-shards.sh
shard="${1:-}"
case "$shard" in
 automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
 data) filters=(--tests 'com.maino.evolve.data.*') ;;
 engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
 observer-terminal) filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*') ;;
 compat) filters=(--tests 'com.maino.evolve.compat.*') ;;
 gradle-check) command=(gradle --build-cache --parallel --max-workers=2 :app:dependencies :app:testReleaseUnitTest :app:assembleRelease :app:lintRelease --stacktrace --console=plain) ;;
 *) echo "::error::Unknown JVM test shard: $shard"; exit 2 ;;
esac
if [[ "$shard" != "gradle-check" ]]; then
 command=(gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace --console=plain)
fi
echo "Running JVM shard: $shard"
echo "Recovery: one retry only for dependency transport or non-OOM daemon crashes; no blind compiler/test retries."
python3 scripts/ci/run_gradle_with_recovery.py --shard "$shard" --inactivity-seconds 300 --per-test-seconds 3000 --max-runtime-seconds 3600 --total-budget-seconds 3900 -- "${command[@]}"
