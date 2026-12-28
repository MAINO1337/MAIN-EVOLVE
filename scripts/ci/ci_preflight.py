#!/usr/bin/env python3
"""Fast source/configuration checks before expensive Gradle jobs."""
import argparse
import json
import re
import sys
from pathlib import Path

# Keep this map aligned with the actual Branch CI matrix and shard runner.
# A package is deliberately rejected until all three agree on its coverage.
SHARDS = {
    "automation": ("com.maino.evolve.automation",),
    "data": ("com.maino.evolve.data",),
    "engine": ("com.maino.evolve.engine",),
    "observer-terminal": ("com.maino.evolve.observer", "com.maino.evolve.terminal"),
}


def validate_repository(root: Path) -> dict:
    errors = []
    counts = {key: 0 for key in SHARDS}
    app = root / "app"
    gradle_file = app / "build.gradle.kts"
    gradle = gradle_file.read_text(encoding="utf-8") if gradle_file.exists() else ""
    gradle = re.sub(r"/\*.*?\*/|//[^\n]*", "", gradle, flags=re.S)
    aidl_root = app / "src/main/aidl"
    aidl = list(aidl_root.rglob("*.aidl")) if aidl_root.exists() else []
    feature = re.search(r"\bbuildFeatures\s*\{([^}]*)\}", gradle, re.S)
    enabled = bool(feature and re.search(r"\baidl\s*=\s*true\b", feature.group(1)))
    if aidl and not enabled:
        errors.append(
            f"Found {len(aidl)} AIDL file(s), but app/build.gradle.kts "
            "does not enable buildFeatures.aidl = true inside buildFeatures."
        )

    for base in (app / "src/main/java", app / "src/main/kotlin"):
        if base.exists():
            for src in base.rglob("*"):
                if src.suffix not in {".kt", ".java"}:
                    continue
                source = src.read_text(encoding="utf-8", errors="replace")
                for imported in re.findall(r"^\s*import\s+([\w.]+)\s*$", source, re.M):
                    if imported.endswith("IDeviceControlService"):
                        package, _, name = imported.rpartition(".")
                        expected = aidl_root / Path(*package.split(".")) / f"{name}.aidl"
                        if not expected.exists():
                            errors.append(
                                f"{src.relative_to(root)} imports {imported}, "
                                f"but {expected.relative_to(root)} is missing."
                            )

    # Detect drift between the Python package ownership map, the actual Gradle
    # shard dispatch and the workflow matrix before expensive jobs are launched.
    workflow = root / ".github/workflows/branch-ci.yml"
    runner = root / "scripts/ci/run-jvm-test-shard.sh"
    if workflow.exists() and runner.exists():
        workflow_text = workflow.read_text(encoding="utf-8")
        runner_text = runner.read_text(encoding="utf-8")
        workflow_ids = set(re.findall(r"^\s*- \{ id: ([a-z0-9-]+) \}", workflow_text, re.M))
        runner_ids = set(re.findall(r"^\s*([a-z0-9-]+)\)\s+(?:filters|command)=", runner_text, re.M))
        expected_ids = set(SHARDS) | {"gradle-check"}
        if workflow_ids != expected_ids:
            errors.append(
                "Branch CI matrix shard IDs do not match the preflight ownership map: "
                f"expected {sorted(expected_ids)}, found {sorted(workflow_ids)}."
            )
        if runner_ids != expected_ids:
            errors.append(
                "JVM shard runner IDs do not match the preflight ownership map: "
                f"expected {sorted(expected_ids)}, found {sorted(runner_ids)}."
            )

    testroot = app / "src/test/java"
    tests = [p for p in testroot.rglob("*") if p.suffix in {".kt", ".java"}] if testroot.exists() else []
    if not tests:
        errors.append("No JVM test sources found under app/src/test/java.")
    for path in tests:
        source = path.read_text(encoding="utf-8", errors="replace")
        match = re.search(r"^\s*package\s+([\w.]+)", source, re.M)
        if not match:
            errors.append(f"{path.relative_to(root)} has no package declaration.")
            continue
        package = match.group(1)
        owners = [
            key for key, roots in SHARDS.items()
            if any(package == prefix or package.startswith(prefix + ".") for prefix in roots)
        ]
        if len(owners) != 1:
            errors.append(
                f"Unassigned or ambiguous JVM test package '{package}' "
                f"in {path.relative_to(root)}."
            )
        else:
            counts[owners[0]] += 1

    return {
        "ok": not errors,
        "aidl_sources": len(aidl),
        "jvm_test_sources": len(tests),
        "shard_source_counts": counts,
        "errors": errors,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--json-output", type=Path)
    args = parser.parse_args()
    result = validate_repository(args.root.resolve())
    serialized = json.dumps(result, indent=2, sort_keys=True)
    print(serialized)
    if args.json_output:
        args.json_output.parent.mkdir(parents=True, exist_ok=True)
        args.json_output.write_text(serialized + "\n", encoding="utf-8")
    for error in result["errors"]:
        print(f"::error::{error}", file=sys.stderr)
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
