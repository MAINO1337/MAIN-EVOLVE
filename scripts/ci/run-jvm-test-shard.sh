#!/usr/bin/env bash
# Run one independently reportable JVM test shard, or the non-test Gradle checks.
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
  gradle-check)
    gradle --build-cache --parallel --max-workers=2 check -x testDebugUnitTest --stacktrace
    exit $?
    ;;
  *)
    echo "::error::Unknown JVM test shard: $shard"
    exit 2
    ;;
esac
echo "Running isolated JVM test shard: $shard"
gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace
