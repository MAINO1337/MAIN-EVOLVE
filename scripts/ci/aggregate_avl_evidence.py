#!/usr/bin/env python3
"""Build one fail-closed, cross-shard MAINO EVOLVE Application Verification Ledger."""
from __future__ import annotations
import argparse
import collections
import hashlib
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(Path(__file__).resolve().parent))
import avl_runtime_evidence as runtime_evidence

JVM_SHARDS = ("automation", "data", "engine", "observer-terminal")
ANDROID_SHARD = "android-instrumentation"
SCHEMA = 1


def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True)


def sha256_json(value):
    return hashlib.sha256(canonical(value).encode("utf-8")).hexdigest()


def record_integrity(record):
    return sha256_json({k: v for k, v in record.items() if k != "integrity_sha256"})


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def _manifest(path, source_sha, run_id, attempt, expected_shard, expected_classes, groups):
    data = read_json(path)
    integrity = data.get("integrity_sha256")
    if integrity != sha256_json({k: v for k, v in data.items() if k != "integrity_sha256"}):
        raise ValueError(f"{path}: manifest integrity mismatch")
    if (data.get("schema") != SCHEMA or data.get("source_sha") != source_sha or
            str(data.get("workflow_run_id")) != str(run_id) or
            str(data.get("workflow_run_attempt")) != str(attempt) or
            data.get("shard") != expected_shard):
        raise ValueError(f"{path}: manifest source/run/shard identity mismatch")
    records = data.get("records")
    if not isinstance(records, list):
        raise ValueError(f"{path}: records must be an array")
    by_class = {}
    for record in records:
        classname = record.get("class")
        if not classname or classname in by_class:
            raise ValueError(f"{path}: missing or duplicate class evidence")
        methods = groups.get(classname, [])
        if classname not in expected_classes or not methods:
            raise ValueError(f"{path}: unexpected class evidence {classname}")
        if record.get("integrity_sha256") != record_integrity(record):
            raise ValueError(f"{path}: class record integrity mismatch: {classname}")
        if (record.get("source_sha") != source_sha or
                str(record.get("workflow_run_id")) != str(run_id) or
                str(record.get("workflow_run_attempt")) != str(attempt) or
                record.get("shard") != expected_shard or
                record.get("outcome") != "success" or
                record.get("execution_state") not in ("EXECUTED", "CACHED") or
                record.get("failures") or record.get("errors") or record.get("skipped")):
            raise ValueError(f"{path}: non-success or mismatched evidence: {classname}")
        expected_ids = {m["test_id"] for m in methods}
        method_results = record.get("method_results", [])
        if (record.get("test_ids") is None or set(record["test_ids"]) != expected_ids or
                record.get("expected_methods") != len(methods) or
                len(method_results) != len(methods) or
                {m.get("test_id") for m in method_results} != expected_ids):
            raise ValueError(f"{path}: incomplete method evidence: {classname}")
        runtime, command = data.get("runtime"), data.get("command")
        if (record.get("runtime_sha256") != sha256_json(runtime) or
                record.get("command_sha256") != sha256_json(command) or
                record.get("fingerprint") != runtime_evidence.class_fingerprint(classname, methods, runtime, command)):
            raise ValueError(f"{path}: class fingerprint/runtime/command mismatch: {classname}")
        actual = {m["test_id"]: m for m in method_results}
        for method in methods:
            result = actual[method["test_id"]]
            expected_fp = sha256_json({
                "test_id": method["test_id"],
                "source_fingerprint": method["source_fingerprint"],
                "runtime_sha256": sha256_json(runtime),
                "command_sha256": sha256_json(command),
            })
            if (result.get("fingerprint") != expected_fp or result.get("outcome") != "success" or
                    result.get("failures") or result.get("errors") or result.get("skipped") or
                    result.get("observed_cases", 0) < 1):
                raise ValueError(f"{path}: invalid per-test evidence: {method['test_id']}")
        by_class[classname] = record
    if set(by_class) != set(expected_classes):
        missing = sorted(set(expected_classes) - set(by_class))
        raise ValueError(f"{path}: missing class evidence: {missing}")
    return data, by_class


def junit_cases(root):
    root = Path(root)
    if not root.exists():
        raise ValueError(f"JUnit result directory missing: {root}")
    files = sorted(root.rglob("TEST-*.xml"))
    if not files:
        raise ValueError(f"No JUnit XML files found under {root}")
    result = collections.defaultdict(lambda: collections.defaultdict(list))
    total = failures = errors = skipped = 0
    for path in files:
        try:
            doc = ET.parse(path).getroot()
        except (ET.ParseError, OSError) as exc:
            raise ValueError(f"Invalid JUnit XML {path}: {exc}") from exc
        suites = [doc] if doc.tag == "testsuite" else list(doc.iter("testsuite"))
        for suite in suites:
            for case in suite.findall("testcase"):
                classname = case.attrib.get("classname", "")
                name = re.sub(r"\[\d+\]$", "", case.attrib.get("name", ""))
                if not classname or not name:
                    raise ValueError(f"JUnit testcase lacks class or method identity: {path}")
                failure = case.find("failure") is not None
                error = case.find("error") is not None
                was_skipped = case.find("skipped") is not None
                result[classname][name].append({
                    "failure": failure, "error": error, "skipped": was_skipped,
                })
                total += 1
                failures += int(failure)
                errors += int(error)
                skipped += int(was_skipped)
    return result, {"test_cases": total, "failures": failures, "errors": errors,
                    "skipped": skipped, "xml_files": len(files)}


def validate_junit(root, expected_groups, label):
    observed, summary = junit_cases(root)
    expected_classes = set(expected_groups)
    if set(observed) != expected_classes:
        raise ValueError(f"{label}: JUnit class set mismatch; missing={sorted(expected_classes-set(observed))}, extra={sorted(set(observed)-expected_classes)}")
    for classname, methods in expected_groups.items():
        expected_names = {m["method"] for m in methods}
        actual_names = set(observed[classname])
        if actual_names != expected_names:
            raise ValueError(f"{label}: method set mismatch for {classname}; missing={sorted(expected_names-actual_names)}, extra={sorted(actual_names-expected_names)}")
        for method_name, cases in observed[classname].items():
            if not cases or any(c["failure"] or c["error"] or c["skipped"] for c in cases):
                raise ValueError(f"{label}: non-passing JUnit case {classname}#{method_name}")
    if summary["failures"] or summary["errors"] or summary["skipped"]:
        raise ValueError(f"{label}: JUnit failures/errors/skips detected: {summary}")
    return summary


def _android_records(manifest_path, inventory_units, source_sha, run_id, attempt):
    if not manifest_path:
        return {}, {"status": "NOT_AVAILABLE", "records": 0, "test_methods": 0}
    path = Path(manifest_path)
    data = read_json(path)
    if data.get("integrity_sha256") != sha256_json({k: v for k, v in data.items() if k != "integrity_sha256"}):
        raise ValueError("Android AVL manifest integrity mismatch")
    if (data.get("schema") != SCHEMA or data.get("source_sha") != source_sha or
            str(data.get("workflow_run_id")) != str(run_id) or
            str(data.get("workflow_run_attempt")) != str(attempt) or
            data.get("shard") != ANDROID_SHARD):
        raise ValueError("Android AVL manifest source/run/shard identity mismatch")
    groups = collections.defaultdict(list)
    for unit in inventory_units:
        if unit.get("kind") == "test-method" and "/src/androidTest/" in unit.get("path", ""):
            if "#" in unit.get("name", ""):
                cls, method = unit["name"].rsplit("#", 1)
                groups[cls].append({"test_id": unit["id"], "method": method,
                                    "source_fingerprint": unit["fingerprint"], "path": unit["path"]})
    scope = data.get("scope")
    package = data.get("package", "")
    expected = {c: sorted(ms, key=lambda x: x["method"]) for c, ms in groups.items()
                if scope in ("full", "full-main") or not package or c == package or c.startswith(package + ".")}
    by_class = {}
    for record in data.get("records", []):
        cls = record.get("class")
        methods = expected.get(cls)
        if not methods or cls in by_class or record.get("integrity_sha256") != record_integrity(record):
            raise ValueError(f"Android AVL unexpected/duplicate/corrupt class record: {cls}")
        if (record.get("outcome") != "success" or record.get("source_sha") != source_sha or
                str(record.get("workflow_run_id")) != str(run_id) or
                str(record.get("workflow_run_attempt")) != str(attempt) or
                record.get("shard") != ANDROID_SHARD or record.get("failures") or
                record.get("errors") or record.get("skipped")):
            raise ValueError(f"Android AVL non-success or mismatched record: {cls}")
        expected_ids = {m["test_id"] for m in methods}
        actual = {m.get("test_id"): m for m in record.get("method_results", [])}
        if (set(actual) != expected_ids or record.get("expected_methods") != len(methods) or
                record.get("runtime_sha256") != sha256_json(data.get("runtime")) or
                record.get("command_sha256") != sha256_json(data.get("command"))):
            raise ValueError(f"Android AVL incomplete evidence: {cls}")
        for method in methods:
            result = actual[method["test_id"]]
            fp = sha256_json({"test_id": method["test_id"],
                "source_fingerprint": method["source_fingerprint"],
                "runtime_sha256": sha256_json(data["runtime"]),
                "command_sha256": sha256_json(data["command"])})
            if result.get("fingerprint") != fp or result.get("outcome") != "success":
                raise ValueError(f"Android AVL method fingerprint/outcome mismatch: {method['test_id']}")
        by_class[cls] = record
    if set(by_class) != set(expected):
        raise ValueError(f"Android AVL missing expected classes: {sorted(set(expected)-set(by_class))}")
    return by_class, {"status": "SUCCESS", "scope": scope, "records": len(by_class),
                      "test_methods": sum(len(v) for v in expected.values()),
                      "runtime_sha256": sha256_json(data["runtime"]),
                      "command_sha256": sha256_json(data["command"]),
                      "manifest_integrity_sha256": data["integrity_sha256"]}


def consolidate(inventory_doc, evidence_root, debug_root, release_root,
                source_sha, run_id, attempt, android_manifest=None):
    inventory = inventory_doc.get("inventory", inventory_doc)
    inventory_plan = inventory_doc.get("plan", {})
    units = inventory.get("units", [])
    if inventory.get("schema") != SCHEMA or not units or not inventory.get("edges"):
        raise ValueError("Application inventory missing schema, units, or dependency graph")
    groups = runtime_evidence.class_groups(units)
    expected_by_shard = {shard: {name for name in groups if runtime_evidence.shard_for_classname(name) == shard}
                         for shard in JVM_SHARDS}
    if set().union(*expected_by_shard.values()) != set(groups):
        raise ValueError("Inventory contains JVM test classes without an assigned shard")
    evidence_root = Path(evidence_root)
    records_by_class, shard_summaries = {}, {}
    for shard in JVM_SHARDS:
        matches = list(evidence_root.rglob(f"avl-evidence-{shard}.json"))
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one {shard} AVL evidence manifest; found {len(matches)}")
        manifest, records = _manifest(matches[0], source_sha, run_id, attempt, shard,
                                       expected_by_shard[shard], groups)
        overlap = set(records_by_class) & set(records)
        if overlap:
            raise ValueError(f"Duplicate class evidence across shards: {sorted(overlap)}")
        records_by_class.update(records)
        shard_summaries[shard] = {
            "status": "SUCCESS", "classes": len(records),
            "test_methods": sum(len(groups[c]) for c in records),
            "manifest_integrity_sha256": manifest["integrity_sha256"],
            "runtime_sha256": sha256_json(manifest["runtime"]),
            "command_sha256": sha256_json(manifest["command"]),
        }
    if set(records_by_class) != set(groups):
        raise ValueError("Cross-shard evidence does not cover every discovered JVM test class")
    debug_summary = validate_junit(debug_root, groups, "Debug JVM")
    release_summary = validate_junit(release_root, groups, "Release full-suite safety")
    if debug_summary["test_cases"] != release_summary["test_cases"]:
        raise ValueError("Debug and Release test-case counts differ")
    android_records, android_summary = _android_records(android_manifest, units, source_sha, run_id, attempt)
    all_records = dict(records_by_class)
    all_records.update(android_records)
    method_states = {}
    for classname, record in all_records.items():
        state = "TESTED" if record.get("outcome") == "success" else "INVALIDATED"
        execution = record.get("execution_state", "EXECUTED")
        for item in record.get("method_results", []):
            method_states[item["test_id"]] = (state, execution if state == "TESTED" else "FAILED")
    consumers = collections.defaultdict(list)
    for unit in units:
        if unit.get("kind") != "test-method":
            continue
        state = method_states.get(unit["id"], ("UNTESTED", "NOT_EXECUTED"))
        for path in unit.get("dependency_paths", [unit.get("path")]):
            consumers[path].append(state)
    unit_states = []
    for unit in units:
        if unit.get("kind") == "test-method":
            state, execution = method_states.get(unit["id"], ("UNTESTED", "NOT_EXECUTED"))
            scope = ANDROID_SHARD if "/src/androidTest/" in unit.get("path", "") else runtime_evidence.shard_for_test_unit(unit)
        else:
            related = consumers.get(unit.get("path"), [])
            if related and all(x[0] == "TESTED" for x in related):
                state = "TESTED"
                execution = "CACHED" if all(x[1] == "CACHED" for x in related) else "EXECUTED"
            elif any(x[0] == "INVALIDATED" for x in related):
                state, execution = "INVALIDATED", "FAILED"
            elif related:
                state, execution = "UNTESTED", "NOT_EXECUTED"
            else:
                state, execution = "UNTESTED", "NOT_COVERED"
            scope = "cross-shard"
        unit_states.append({"unit_id": unit.get("id"), "path": unit.get("path"),
            "kind": unit.get("kind"), "verification_state": state,
            "execution_state": execution, "coverage_scope": scope})
    state_counts = collections.Counter(x["verification_state"] for x in unit_states)
    ledger = {
        "schema": SCHEMA, "source_sha": source_sha, "workflow_run_id": int(run_id),
        "workflow_run_attempt": int(attempt),
        "inventory_sha256": sha256_json(inventory),
        "dependency_graph_sha256": inventory.get("dependency_graph_sha256"),
        "file_count": inventory.get("file_count"), "unit_count": len(units),
        "test_unit_count": sum(u.get("kind") == "test-method" for u in units),
        "jvm": {"status": "SUCCESS", "debug": debug_summary,
                "release_full_suite_safety": release_summary,
                "shards": shard_summaries, "class_count": len(records_by_class),
                "test_methods": sum(len(groups[c]) for c in records_by_class)},
        "android_instrumentation": android_summary,
        "deleted_units": inventory_plan.get("deleted_units", []),
        "renamed_units": inventory_plan.get("renamed_units", []),
        "verification_state_counts": dict(sorted(state_counts.items())),
        "unit_states": unit_states,
        "class_evidence": list(all_records.values()),
    }
    ledger["integrity_sha256"] = sha256_json(ledger)
    return ledger


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--inventory", type=Path, required=True)
    ap.add_argument("--evidence-root", type=Path, required=True)
    ap.add_argument("--debug-junit-root", type=Path, required=True)
    ap.add_argument("--release-junit-root", type=Path, required=True)
    ap.add_argument("--android-manifest", type=Path)
    ap.add_argument("--source-sha", required=True)
    ap.add_argument("--run-id", required=True)
    ap.add_argument("--run-attempt", required=True)
    ap.add_argument("--output", type=Path, required=True)
    args = ap.parse_args()
    ledger = consolidate(read_json(args.inventory), args.evidence_root,
        args.debug_junit_root, args.release_junit_root, args.source_sha,
        args.run_id, args.run_attempt, args.android_manifest)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(ledger, sort_keys=True, separators=(",", ":")) + "\n", encoding="utf-8")
    print(json.dumps({"units": ledger["unit_count"], "jvm_classes": ledger["jvm"]["class_count"],
        "jvm_methods": ledger["jvm"]["test_methods"], "debug_cases": ledger["jvm"]["debug"]["test_cases"],
        "release_cases": ledger["jvm"]["release_full_suite_safety"]["test_cases"],
        "android": ledger["android_instrumentation"]["status"],
        "states": ledger["verification_state_counts"], "integrity": ledger["integrity_sha256"]}, sort_keys=True))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, KeyError, json.JSONDecodeError) as exc:
        print(f"AVL CONSOLIDATION FAILED CLOSED: {exc}", file=sys.stderr)
        raise SystemExit(2)
