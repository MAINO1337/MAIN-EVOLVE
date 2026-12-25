#!/usr/bin/env bash
# Run one independently reportable JVM test shard, or focused release-variant compilation.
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
    # Unit tests are covered by the four JVM shards and lint has its own job.
    # Compile the release variant without rerunning release unit tests or lint.
    gradle --build-cache --parallel --max-workers=2 \
      :app:compileReleaseKotlin :app:compileReleaseJavaWithJavac \
      --stacktrace --console=plain
    exit $?
    ;;
  *)
    echo "::error::Unknown JVM test shard: $shard"
    exit 2
    ;;
esac
echo "Running isolated JVM test shard: $shard"
gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace
