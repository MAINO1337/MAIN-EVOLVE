#!/usr/bin/env bash
# Fail closed if a new JVM test package has not been assigned to a CI shard.
set -euo pipefail
root="app/src/test/java"
[[ -d "$root" ]] || { echo "::error::JVM test source directory is missing: $root"; exit 1; }
count=0
while IFS= read -r -d '' file; do
  count=$((count + 1))
  package_name="$(sed -nE 's/^package[[:space:]]+([A-Za-z0-9_.]+).*$/\1/p' "$file" | head -n 1)"
  case "$package_name" in
    com.maino.evolve.automation|com.maino.evolve.automation.*|com.maino.evolve.data|com.maino.evolve.data.*|com.maino.evolve.engine|com.maino.evolve.engine.*|com.maino.evolve.observer|com.maino.evolve.observer.*|com.maino.evolve.terminal|com.maino.evolve.terminal.*|com.maino.evolve.network|com.maino.evolve.network.*)
      ;;
    *)
      echo "::error::Unassigned JVM test shard package '$package_name' in $file"
      exit 1
      ;;
  esac
done < <(find "$root" -type f \( -name '*.kt' -o -name '*.java' \) -print0)
if [[ "$count" -eq 0 ]]; then
  echo "::error::No JVM tests were discovered under $root"
  exit 1
fi
echo "Validated shard coverage for $count JVM test source files."
