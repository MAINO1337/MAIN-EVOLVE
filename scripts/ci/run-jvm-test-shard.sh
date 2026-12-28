#!/usr/bin/env bash
set -euo pipefail
bash scripts/ci/validate-jvm-test-shards.sh
shard="${1:-}"
class_json="${2:-[]}"
case "$shard" in
 automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
 data) filters=(--tests 'com.maino.evolve.data.*') ;;
 engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
 observer-terminal) filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*') ;;
 compat) filters=(--tests 'com.maino.evolve.compat.*') ;;
 class-*)
   mapfile -t classes < <(python3 -c 'import json,sys; values=json.loads(sys.argv[1]); assert values and len(values) <= 4; [print(v) for v in values]' "$class_json")
   [[ "${#classes[@]}" -gt 0 ]] || { echo "::error::Class shard has no test classes: $shard"; exit 2; }
   filters=()
   for test_class in "${classes[@]}"; do
     [[ "$test_class" =~ ^[A-Za-z0-9_.]+$ ]] || { echo "::error::Invalid test class filter: $test_class"; exit 2; }
     filters+=(--tests "$test_class")
   done
   ;;
 gradle-check) command=(gradle --build-cache --parallel --max-workers=2 :app:testReleaseUnitTest --stacktrace --console=plain) ;;
 *) echo "::error::Unknown JVM test shard: $shard"; exit 2 ;;
esac
if [[ "$shard" != "gradle-check" ]]; then
 command=(gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace --console=plain)
fi
echo "Running JVM shard: $shard"
if [[ "$shard" != "gradle-check" ]]; then printf 'Isolated test classes: %s\n' "${classes[@]}"; fi
echo "Recovery: one retry only for dependency transport or non-OOM daemon crashes; no blind compiler/test retries."
python3 scripts/ci/run_gradle_with_recovery.py --shard "$shard" --inactivity-seconds 300 --per-test-seconds 3000 --max-runtime-seconds 3600 --total-budget-seconds 3900 -- "${command[@]}"
