#!/usr/bin/env bash
set -euo pipefail
bash scripts/ci/validate-jvm-test-shards.sh
shard="${1:-}"
case "$shard" in
 automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
 data) filters=(--tests 'com.maino.evolve.data.*') ;;
 engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
 observer-terminal) filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*' --tests 'com.maino.evolve.network.*') ;;
 compat) filters=(--tests 'com.maino.evolve.compat.*') ;;
 gradle-check) command=(gradle --build-cache --parallel --max-workers=2 :app:testReleaseUnitTest --stacktrace --console=plain) ;;
 *) echo "::error::Unknown JVM test shard: $shard"; exit 2 ;;
esac
if [[ "$shard" == "gradle-check" && -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "executed=true" >> "$GITHUB_OUTPUT"
  echo "avl_coverage=full" >> "$GITHUB_OUTPUT"
  echo "selected_classes=full-release-suite" >> "$GITHUB_OUTPUT"
fi
if [[ "$shard" != "gradle-check" ]]; then
  if [[ -n "${AVL_CLASS_PLAN_FILE:-}" && -f "${AVL_CLASS_PLAN_FILE}" ]] && python3 - "${AVL_CLASS_PLAN_FILE}" <<'PY' >/dev/null 2>&1
import json,re,sys
plan=json.load(open(sys.argv[1],encoding="utf-8"))
assert isinstance(plan.get("selected_classes"),list)
assert isinstance(plan.get("cached_classes"),list)
assert isinstance(plan.get("requires_package_fallback"),bool)
for item in plan["selected_classes"]+plan["cached_classes"]:
    assert re.fullmatch(r"[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*",item.get("selector",""))
PY
then
    mapfile -t selected_classes < <(python3 - "${AVL_CLASS_PLAN_FILE}" <<'PY'
import json,sys
plan=json.load(open(sys.argv[1],encoding="utf-8"))
for item in plan.get("selected_classes",[]):
    print(item["selector"])
PY
)
    selected_count="${#selected_classes[@]}"
    cached_count="$(python3 - "${AVL_CLASS_PLAN_FILE}" <<'PY'
import json,sys
print(len(json.load(open(sys.argv[1],encoding="utf-8")).get("cached_classes",[])))
PY
)"
    total_count=$((selected_count + cached_count))
    package_fallback="$(python3 - "${AVL_CLASS_PLAN_FILE}" <<'PY'
import json,sys
print("true" if json.load(open(sys.argv[1],encoding="utf-8")).get("requires_package_fallback") else "false")
PY
)"
    if [[ "$package_fallback" == "true" ]]; then
      echo "::warning::AVL found a multi-class test source file; executing the complete package shard instead of unsafe class selectors."
      case "$shard" in
        automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
        data) filters=(--tests 'com.maino.evolve.data.*') ;;
        engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
        observer-terminal) filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*' --tests 'com.maino.evolve.network.*') ;;
      esac
      coverage=full
    elif (( total_count == 0 )); then
      echo "::warning::AVL plan contains no class units for shard $shard; falling back to the full package suite."
      case "$shard" in
        automation) filters=(--tests 'com.maino.evolve.automation.*') ;;
        data) filters=(--tests 'com.maino.evolve.data.*') ;;
        engine) filters=(--tests 'com.maino.evolve.engine.*') ;;
        observer-terminal) filters=(--tests 'com.maino.evolve.observer.*' --tests 'com.maino.evolve.terminal.*' --tests 'com.maino.evolve.network.*') ;;
      esac
      coverage=full
    elif (( selected_count == 0 )); then
      echo "AVL: all $cached_count class-atomic test units have trusted exact evidence; no JVM test process required."
      if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
        echo "executed=false" >> "$GITHUB_OUTPUT"
        echo "avl_coverage=cached" >> "$GITHUB_OUTPUT"
        echo "selected_classes=0" >> "$GITHUB_OUTPUT"
      fi
      exit 0
    elif [[ "$package_fallback" != "true" ]]; then
      filters=()
      for selector in "${selected_classes[@]}"; do filters+=(--tests "$selector"); done
      if (( selected_count == total_count )); then coverage=full; else coverage=partial; fi
      echo "AVL class-atomic selection: $selected_count selected; $cached_count verified cached."
    fi
else
  coverage=full
  echo "::warning::AVL class plan missing or invalid; fail-closed full package shard."
fi
  if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    echo "executed=true" >> "$GITHUB_OUTPUT"
    echo "avl_coverage=${coverage:-full}" >> "$GITHUB_OUTPUT"
    echo "selected_classes=${selected_count:-0}" >> "$GITHUB_OUTPUT"
  fi
  command=(gradle --build-cache --parallel --max-workers=2 testDebugUnitTest "${filters[@]}" --stacktrace --console=plain)
fi
echo "Running JVM shard: $shard"
echo "Recovery: one retry only for dependency transport or non-OOM daemon crashes; no blind compiler/test retries."
python3 scripts/ci/run_gradle_with_recovery.py --shard "$shard" --inactivity-seconds 300 --per-test-seconds 3000 --max-runtime-seconds 3600 --total-budget-seconds 3900 -- "${command[@]}"
