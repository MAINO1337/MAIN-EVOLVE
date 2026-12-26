#!/usr/bin/env python3
"""Create deterministic JVM test-class shards using verified JUnit history."""
import argparse, json, math, re, statistics
from pathlib import Path
PACKAGE_RE = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)", re.MULTILINE)
SOURCE_SUFFIXES = {".kt", ".java"}

def discover_test_classes(root: Path):
    test_root = root / "app/src/test/java"
    if not test_root.is_dir(): raise ValueError(f"JVM test source directory is missing: {test_root}")
    classes = []
    for path in sorted(p for p in test_root.rglob("*") if p.is_file() and p.suffix in SOURCE_SUFFIXES):
        match = PACKAGE_RE.search(path.read_text(encoding="utf-8", errors="replace"))
        if not match: raise ValueError(f"Test source has no package declaration: {path}")
        classes.append({"name": f"{match.group(1)}.{path.stem}", "path": path.as_posix(), "source_bytes": max(1, path.stat().st_size)})
    if not classes: raise ValueError(f"No JVM test sources found under {test_root}")
    names = [item["name"] for item in classes]
    if len(names) != len(set(names)): raise ValueError("Duplicate JVM test class names were discovered; class-level filters would be ambiguous.")
    return classes

def read_duration_history(path: Path | None):
    """Bad or missing history safely degrades to the original source-size heuristic."""
    if path is None or not path.is_file(): return {}
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
        if payload.get("schema_version") != 1 or not isinstance(payload.get("classes"), dict): return {}
        result = {}
        for name, value in payload["classes"].items():
            if isinstance(name, str) and name and isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value) and value > 0:
                result[name] = float(value)
        return result
    except (OSError, UnicodeError, json.JSONDecodeError, AttributeError, TypeError, ValueError):
        return {}

def plan_shards(root: Path, max_classes: int = 4, timings: Path | None = None):
    if max_classes < 1: raise ValueError("max_classes must be at least 1")
    classes = discover_test_classes(root)
    history = read_duration_history(timings)
    measured = [history[item["name"]] for item in classes if item["name"] in history]
    rate = statistics.median(history[item["name"]] / item["source_bytes"] for item in classes if item["name"] in history) if measured else 0.0
    for item in classes:
        seconds = history.get(item["name"])
        if seconds is None and rate: seconds = item["source_bytes"] * rate
        item["estimated_seconds"] = seconds
        item["sort_weight"] = seconds if seconds is not None else float(item["source_bytes"])
    shard_count = math.ceil(len(classes) / max_classes)
    bins = [{"classes": [], "seconds": 0.0, "source_bytes": 0} for _ in range(shard_count)]
    for item in sorted(classes, key=lambda value: (-value["sort_weight"], -value["source_bytes"], value["name"])):
        candidates = [i for i, bucket in enumerate(bins) if len(bucket["classes"]) < max_classes]
        index = min(candidates, key=lambda i: (bins[i]["seconds"] if measured else bins[i]["source_bytes"], len(bins[i]["classes"]), i))
        bins[index]["classes"].append(item)
        if item["estimated_seconds"] is not None: bins[index]["seconds"] += item["estimated_seconds"]
        bins[index]["source_bytes"] += item["source_bytes"]
    suites = []
    for index, bucket in enumerate(bins, start=1):
        suites.append({"id": f"class-{index:03d}", "classes": sorted(item["name"] for item in bucket["classes"]),
            "source_count": len(bucket["classes"]), "estimated_source_bytes": bucket["source_bytes"],
            "estimated_seconds": round(bucket["seconds"], 3) if measured else None})
    suites.append({"id": "gradle-check", "classes": [], "source_count": 0, "estimated_source_bytes": 0, "estimated_seconds": None})
    return suites

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--max-classes", type=int, default=4)
    parser.add_argument("--timings", type=Path, default=Path(__file__).resolve().with_name("jvm-test-duration-baseline.json"))
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    suites = plan_shards(args.root.resolve(), args.max_classes, args.timings)
    rendered = json.dumps(suites, separators=(",", ":"), sort_keys=True)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(suites, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(rendered)
    return 0
if __name__ == "__main__":
    try: raise SystemExit(main())
    except ValueError as error: raise SystemExit(f"JVM_SHARD_PLANNING_ERROR: {error}")
