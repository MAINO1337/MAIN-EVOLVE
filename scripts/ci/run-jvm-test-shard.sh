#!/usr/bin/env bash
# Run one independently reportable JVM test shard, or release-variant unit tests.
set -euo pipefail
bash scripts/ci/validate-jvm-test-shards.sh
shard="${1:-}"
case "$shard" in
  automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
  data) filters=(--tests 'com.maino.evolve.data.*') ;;
  engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
  observer-terminal)
    filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*')
    ;;
  compat) filters=(--tests 'com.maino.evolve.compat.*') ;;
  gradle-check)
    # Keep the release-variant unit-test check separate from debug package shards.
    command=(gradle --build-cache --parallel --max-workers=2 :app:testReleaseUnitTest --stacktrace --console=plain)
    ;;
  *)
    echo "::error::Unknown JVM test shard: $shard"
    exit 2
    ;;
esac

if [[ "$shard" != "gradle-check" ]]; then
  command=(gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace --console=plain)
fi

echo "Running isolated JVM test shard: $shard"
echo "Watchdog policy: 300s without Gradle output; 900s maximum shard runtime."
python3 scripts/ci/gradle_inactivity_watchdog.py \
  --inactivity-seconds 300 \
  --max-runtime-seconds 900 \
  --terminate-grace-seconds 10 \
  -- "${command[@]}"
