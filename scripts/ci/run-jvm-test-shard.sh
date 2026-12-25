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
    # Debug unit tests are partitioned into five shards; lint has its own job.
    # Preserve release-variant unit tests without invoking the broad check lifecycle.
    gradle --build-cache --parallel --max-workers=2 \
      :app:testReleaseUnitTest --stacktrace --console=plain
    exit $?
    ;;
  *)
    echo "::error::Unknown JVM test shard: $shard"
    exit 2
    ;;
esac
echo "Running isolated JVM test shard: $shard"
gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace
