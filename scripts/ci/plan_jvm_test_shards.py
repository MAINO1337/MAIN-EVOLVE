#!/usr/bin/env python3
"""Create deterministic, bounded JVM test-class shards for fast CI feedback."""
import argparse
import json
import math
import re
from pathlib import Path

PACKAGE_RE = re.compile(r"^\\s*package\\s+([A-Za-z0-9_.]+)", re.MULTILINE)
SOURCE_SUFFIXES = {".kt", ".java"}


def discover_test_classes(root: Path):
    test_root = root / "app/src/test/java"
    if not test_root.is_dir():
        raise ValueError(f"JVM test source directory is missing: {test_root}")
    classes = []
    for path in sorted(p for p in test_root.rglob("*") if p.is_file() and p.suffix in SOURCE_SUFFIXES):
        source = path.read_text(encoding="utf-8", errors="replace")
        match = PACKAGE_RE.search(source)
        if not match:
            raise ValueError(f"Test source has no package declaration: {path}")
        class_name = f"{match.group(1)}.{path.stem}"
        classes.append({"name": class_name, "path": path.as_posix(), "weight": max(1, path.stat().st_size)})
    if not classes:
        raise ValueError(f"No JVM test sources found under {test_root}")
    names = [item["name"] for item in classes]
    if len(names) != len(set(names)):
        raise ValueError("Duplicate JVM test class names were discovered; class-level filters would be ambiguous.")
    return classes


def plan_shards(root: Path, max_classes: int = 4):
    if max_classes < 1:
        raise ValueError("max_classes must be at least 1")
    classes = discover_test_classes(root)
    shard_count = math.ceil(len(classes) / max_classes)
    bins = [{"classes": [], "weight": 0} for _ in range(shard_count)]
    # Largest-source-first packing is deterministic and a useful initial proxy
    # until JUnit timing history is available for each class.
    for item in sorted(classes, key=lambda value: (-value["weight"], value["name"])):
        candidates = [i for i, bucket in enumerate(bins) if len(bucket["classes"]) < max_classes]
        index = min(candidates, key=lambda i: (bins[i]["weight"], len(bins[i]["classes"]), i))
        bins[index]["classes"].append(item)
        bins[index]["weight"] += item["weight"]
    suites = []
    for index, bucket in enumerate(bins, start=1):
        suites.append({
            "id": f"class-{index:03d}",
            "classes": sorted(item["name"] for item in bucket["classes"]),
            "source_count": len(bucket["classes"]),
            "estimated_source_bytes": bucket["weight"],
        })
    suites.append({"id": "gradle-check", "classes": [], "source_count": 0, "estimated_source_bytes": 0})
    return suites


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--max-classes", type=int, default=4)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    suites = plan_shards(args.root.resolve(), args.max_classes)
    rendered = json.dumps(suites, separators=(",", ":"), sort_keys=True)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(suites, indent=2, sort_keys=True) + "\\n", encoding="utf-8")
    print(rendered)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ValueError as error:
        raise SystemExit(f"JVM_SHARD_PLANNING_ERROR: {error}")
