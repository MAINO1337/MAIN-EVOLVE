#!/usr/bin/env python3
"""Build a cross-workflow, cross-shard MAINO EVOLVE Application Verification Ledger.

The ledger combines exact-head JVM shard evidence, the mandatory full Release
suite, and Android instrumentation evidence. Missing or ambiguous evidence is
UNTESTED/INVALIDATED; it is never silently promoted to TESTED.
"""
from __future__ import annotations
import argparse
import hashlib
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

import avl_runtime_evidence as E

SHARDS = ("automation", "data", "engine", "observer-terminal")


def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True)


def digest(value):
    return hashlib.sha256(value).hexdigest()


def digest_json(value):
    return digest(canonical(value).encode("utf-8"))


def clean_integrity(value):
    return {k: v for k, v in value.items() if k != "integrity_sha256"}


def valid_integrity(value):
    return isinstance(value, dict) and value.get("integrity_sha256") == digest_json(clean_integrity(value))


def load_inventory(path):
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    inventory = data.get("inventory", data)
    if not isinstance(inventory, dict) or not isinstance(inventory.get("units"), list):
        raise ValueError("AVL inventory is missing its unit collection")
    inventory["_plan"] = data.get("plan", {}) if isinstance(data, dict) else {}
    return inventory


ROBOLECTRIC_MULTI_SDK_CLASSES = {
    "com.maino.evolve.network.WifiSessionRobolectricTest",
}
ROBOLECTRIC_SDKS = ("31", "33", "34")


def junit_cases(root):
    root = Path(root)
    raw_cases = []
    hashes = []
    if not root.exists():
        return raw_cases, hashes
    for path in sorted(root.rglob("TEST-*.xml")):
        raw = path.read_bytes()
        hashes.append({"path": path.relative_to(root).as_posix(), "sha256": digest(raw)})
        document = ET.fromstring(raw)
        suites = [document] if document.tag == "testsuite" else list(document.iter("testsuite"))
        for suite in suites:
            for case in suite.findall("testcase"):
                classname = case.attrib.get("classname") or suite.attrib.get("name", "")
                raw_name = case.attrib.get("name", "")
                sdk_variant = None
                if classname in ROBOLECTRIC_MULTI_SDK_CLASSES:
                    match = re.fullmatch(r"(.+)\[(31|33|34)\]", raw_name)
                    if match:
                        name, sdk_variant = match.group(1), match.group(2)
                    else:
                        # Robolectric labels explicit API 31/33 runs, while the
                        # configured highest API (34) is emitted without a suffix.
                        name, sdk_variant = raw_name, "34"
                else:
                    name = re.sub(r"\[\d+\]$", "", raw_name)
                if classname and name:
                    raw_cases.append({
                        "class": classname,
                        "method": name,
                        "sdk_variant": sdk_variant,
                        "failure": case.find("failure") is not None,
                        "error": case.find("error") is not None,
                        "skipped": case.find("skipped") is not None,
                        "time": float(case.attrib.get("time", "0") or 0),
                    })

    grouped = defaultdict(list)
    for case in raw_cases:
        grouped[(case["class"], case["method"])].append(case)

    cases = []
    for (classname, method), executions in sorted(grouped.items()):
        if classname in ROBOLECTRIC_MULTI_SDK_CLASSES:
            variants = [item["sdk_variant"] for item in executions]
            if len(variants) != len(ROBOLECTRIC_SDKS) or set(variants) != set(ROBOLECTRIC_SDKS):
                raise ValueError(
                    f"Robolectric multi-SDK test {classname}#{method} must execute exactly once "
                    f"on SDKs {','.join(ROBOLECTRIC_SDKS)}; observed={variants}"
                )
            cases.append({
                "class": classname,
                "method": method,
                "failure": any(item["failure"] for item in executions),
                "error": any(item["error"] for item in executions),
                "skipped": any(item["skipped"] for item in executions),
                "time": sum(item["time"] for item in executions),
                "execution_count": len(executions),
                "sdk_variants": sorted(variants, key=int),
            })
        else:
            if len(executions) != 1:
                raise ValueError(f"duplicate JUnit test case identifier: {classname}#{method}")
            item = executions[0]
            item["execution_count"] = 1
            cases.append(item)
    return cases, hashes

def case_summary(cases):
    return {
        "tests": len(cases),
        "executions": sum(x.get("execution_count", 1) for x in cases),
        "failures": sum(x["failure"] for x in cases),
        "errors": sum(x["error"] for x in cases),
        "skipped": sum(x["skipped"] for x in cases),
        "classes": len({x["class"] for x in cases}),
        "case_ids": sorted({(x["class"], x["method"]) for x in cases}),
    }


def expected_cases(units, android=False):
    rows = set()
    for unit in units:
        if unit.get("kind") != "test-method":
            continue
        is_android = "/src/androidTest/" in unit.get("path", "")
        if is_android != android:
            continue
        name = unit.get("name", "")
        if "#" not in name:
            continue
        classname, method = name.rsplit("#", 1)
        rows.add((classname, method))
    return rows


def _test_groups(units, android):
    groups = defaultdict(list)
    for unit in units:
        if unit.get("kind") != "test-method":
            continue
        is_android = "/src/androidTest/" in unit.get("path", "")
        if is_android != android:
            continue
        name = unit.get("name", "")
        if "#" not in name:
            continue
        classname, method = name.rsplit("#", 1)
        groups[classname].append({
            "test_id": unit["id"],
            "method": method,
            "source_fingerprint": unit["fingerprint"],
            "path": unit["path"],
            "dependency_paths": unit.get("dependency_paths", [unit["path"]]),
        })
    return {k: sorted(v, key=lambda x: x["method"]) for k, v in groups.items()}


def verify_jvm_record(record, manifest, classname, methods, source_sha, run_id, run_attempt):
    if not isinstance(record, dict) or record.get("integrity_sha256") != E.record_integrity(record):
        return False, "record-integrity"
    if (record.get("source_sha") != source_sha or
        str(record.get("workflow_run_id")) != str(run_id) or
        str(record.get("workflow_run_attempt")) != str(run_attempt)):
        return False, "record-source-or-run-provenance"
    if record.get("outcome") != "success" or any(record.get(k, 0) for k in ("failures", "errors", "skipped")):
        return False, "record-not-successful"
    if record.get("class") != classname or record.get("shard") != manifest.get("shard"):
        return False, "record-class-or-shard-mismatch"
    if record.get("fingerprint") != E.class_fingerprint(classname, methods, manifest["runtime"], manifest["command"]):
        return False, "class-fingerprint-mismatch"
    if record.get("runtime_sha256") != E.sha256_json(manifest["runtime"]) or record.get("command_sha256") != E.sha256_json(manifest["command"]):
        return False, "runtime-or-command-mismatch"
    if len(record.get("test_ids", [])) != len(methods) or set(record.get("test_ids", [])) != {x["test_id"] for x in methods}:
        return False, "test-id-set-mismatch"
    if record.get("expected_methods") != len(methods):
        return False, "expected-method-count-mismatch"
    results = {x.get("test_id"): x for x in record.get("method_results", [])}
    if len(results) != len(record.get("method_results", [])) or set(results) != {x["test_id"] for x in methods}:
        return False, "method-result-set-mismatch"
    rh, ch = E.sha256_json(manifest["runtime"]), E.sha256_json(manifest["command"])
    for method in methods:
        item = results[method["test_id"]]
        expected = E.sha256_json({
            "test_id": method["test_id"],
            "source_fingerprint": method["source_fingerprint"],
            "runtime_sha256": rh,
            "command_sha256": ch,
        })
        if (item.get("fingerprint") != expected or item.get("outcome") != "success" or
            item.get("observed_cases", 0) < 1):
            return False, "method-fingerprint-or-outcome-mismatch"
        if any(item.get(k, 0) for k in ("failures", "errors", "skipped")):
            return False, "method-has-failures-errors-or-skips"
    if record.get("execution_state") == "CACHED" and not isinstance(record.get("evidence_origin"), dict):
        return False, "cached-evidence-origin-missing"
    if record.get("execution_state", "EXECUTED") not in ("EXECUTED", "CACHED"):
        return False, "invalid-execution-state"
    return True, "verified"


def verify_jvm_shards(jvm_root, inventory, source_sha, run_id, run_attempt):
    root = Path(jvm_root)
    groups = _test_groups(inventory["units"], android=False)
    verified = {}
    manifests = {}
    problems = []
    for shard in SHARDS:
        path = root / "ci-diagnostics" / f"avl-evidence-{shard}.json"
        if not path.is_file():
            problems.append(f"{shard}: evidence manifest missing")
            continue
        manifest = json.loads(path.read_text(encoding="utf-8"))
        if not valid_integrity(manifest):
            problems.append(f"{shard}: manifest integrity mismatch")
            continue
        if (manifest.get("source_sha") != source_sha or
            str(manifest.get("workflow_run_id")) != str(run_id) or
            str(manifest.get("workflow_run_attempt")) != str(run_attempt) or
            manifest.get("shard") != shard):
            problems.append(f"{shard}: source/run/attempt/shard provenance mismatch")
            continue
        if not isinstance(manifest.get("runtime"), dict) or not isinstance(manifest.get("command"), dict):
            problems.append(f"{shard}: runtime or command descriptor missing")
            continue
        runner_inputs = manifest["command"].get("runner_inputs", {})
        for relative, expected_hash in runner_inputs.items():
            tracked = Path(relative)
            actual_hash = digest(tracked.read_bytes()) if tracked.is_file() else "missing"
            if actual_hash != expected_hash:
                problems.append(f"{shard}: command input fingerprint mismatch for {relative}")
        if any(problem.startswith(f"{shard}: command input fingerprint mismatch") for problem in problems):
            continue
        record_list = manifest.get("records", [])
        records = {x.get("class"): x for x in record_list}
        if len(records) != len(record_list):
            problems.append(f"{shard}: duplicate class evidence records")
            continue
        expected_classes = {
            name: methods for name, methods in groups.items()
            if E.shard_for_classname(name) == shard
        }
        if set(records) != set(expected_classes):
            problems.append(
                f"{shard}: class coverage mismatch; expected {len(expected_classes)}, got {len(records)}"
            )
            continue
        shard_ok = True
        for classname, methods in expected_classes.items():
            ok, reason = verify_jvm_record(records[classname], manifest, classname, methods, source_sha, run_id, run_attempt)
            if not ok:
                problems.append(f"{shard}/{classname}: {reason}")
                shard_ok = False
                continue
            verified[classname] = {
                "record": records[classname],
                "runtime": manifest["runtime"],
                "command": manifest["command"],
                "shard": shard,
            }
        if shard_ok:
            manifests[shard] = {
                "sha256": digest(path.read_bytes()),
                "record_count": len(records),
                "runtime_sha256": E.sha256_json(manifest["runtime"]),
                "command_sha256": E.sha256_json(manifest["command"]),
            }
    return verified, manifests, problems


def build_android_evidence(inventory, junit_root, source_sha, run_id, run_attempt, scope, env=None):
    units = inventory["units"]
    groups = _test_groups(units, android=True)
    cases, report_hashes = junit_cases(junit_root)
    observed = defaultdict(list)
    for case in cases:
        observed[case["class"]].append(case)
    env = dict(env or {})
    runtime = E.runtime_descriptor("android-instrumentation", env)
    def adb_property(name):
        try:
            result = subprocess.run(
                ["adb", "shell", "getprop", name], capture_output=True,
                text=True, timeout=8, check=False
            )
            return result.stdout.strip() or "unavailable"
        except (OSError, subprocess.TimeoutExpired):
            return "unavailable"
    observed_sdk = adb_property("ro.build.version.sdk")
    requested_sdk = str(env.get("ANDROID_API_LEVEL", "34"))
    if observed_sdk not in ("unavailable", requested_sdk):
        raise ValueError(f"Android emulator API mismatch: requested {requested_sdk}, observed {observed_sdk}")
    runtime.update({
        "android_api": requested_sdk,
        "android_abi": env.get("ANDROID_ABI", "x86_64"),
        "android_target": env.get("ANDROID_TARGET", "default"),
        "emulator_arch": adb_property("ro.product.cpu.abi"),
        "emulator_build_fingerprint": adb_property("ro.build.fingerprint"),
        "emulator_device": adb_property("ro.product.device"),
        "emulator_model": adb_property("ro.product.model"),
        "emulator_release": adb_property("ro.build.version.release"),
        "emulator_sdk": observed_sdk,
        "emulator_security_patch": adb_property("ro.build.version.security_patch"),
    })
    runner_inputs = {}
    for relative in (
        ".github/workflows/pr-android-instrumentation.yml",
        "scripts/ci/android-instrumentation.sh",
        "scripts/ci/revoke_shizuku_authorization.py",
        "scripts/ci/avl_android_evidence.py",
        "scripts/ci/avl_consolidate.py",
        "scripts/ci/application_verification_ledger.py",
        "app/build.gradle.kts",
    ):
        path = Path(relative)
        runner_inputs[relative] = digest(path.read_bytes()) if path.is_file() else "missing"
    command = {
        "schema": 1,
        "runner": "Gradle connectedDebugAndroidTest / AndroidJUnitRunner",
        "emulator_action": "reactivecircus/android-emulator-runner@v2",
        "task": ":app:connectedDebugAndroidTest",
        "shizuku_authorization_protocol": "instrumented-grant; host-manager-revoke; fresh-process-post-revocation-probe",
        "scope": scope,
        "package_filter": env.get("INSTRUMENTATION_PACKAGE", ""),
        "api_level": runtime["android_api"],
        "abi": runtime["android_abi"],
        "target": runtime["android_target"],
        "gradle_flags": ["--build-cache", "--parallel", "--max-workers=2", "--stacktrace", "--console=plain"],
        "emulator_flags": ["-no-snapshot", "-no-window", "-gpu", "swiftshader_indirect", "-noaudio", "-no-boot-anim", "-camera-back", "none", "-memory", "3072", "-no-metrics"],
        "emulator_boot_timeout_seconds": 600,
        "disable_animations": True,
        "emulator_channel": "stable",
        "runner_inputs": runner_inputs,
    }
    rh, ch = E.sha256_json(runtime), E.sha256_json(command)
    records, states = [], {}
    for classname, methods in sorted(groups.items()):
        expected = {x["method"] for x in methods}
        found = observed.get(classname, [])
        actual = {x["method"] for x in found}
        complete = bool(found) and actual == expected and all(
            not x["failure"] and not x["error"] and not x["skipped"] for x in found
        )
        method_results = []
        for method in methods:
            method_cases = [x for x in found if x["method"] == method["method"]]
            ok = bool(method_cases) and all(not x["failure"] and not x["error"] and not x["skipped"] for x in method_cases)
            method_results.append({
                "test_id": method["test_id"],
                "method": method["method"],
                "fingerprint": E.sha256_json({
                    "test_id": method["test_id"],
                    "source_fingerprint": method["source_fingerprint"],
                    "runtime_sha256": rh,
                    "command_sha256": ch,
                }),
                "outcome": "success" if ok else "incomplete",
                "observed_cases": len(method_cases),
                "failures": sum(x["failure"] for x in method_cases),
                "errors": sum(x["error"] for x in method_cases),
                "skipped": sum(x["skipped"] for x in method_cases),
            })
            states[method["test_id"]] = {
                "unit_id": method["test_id"],
                "path": method["path"],
                "kind": "test-method",
                "verification_state": "TESTED" if ok else ("INVALIDATED" if method_cases else "UNTESTED"),
                "execution_state": "EXECUTED" if ok else ("FAILED" if method_cases else "NOT_EXECUTED"),
                "coverage_scope": "android-instrumentation",
            }
        if found:
            record = {
                "schema": 1,
                "class": classname,
                "shard": "android-instrumentation",
                "test_ids": [x["test_id"] for x in methods],
                "method_results": method_results,
                "fingerprint": E.sha256_json({
                    "schema": 1, "class": classname, "methods": methods,
                    "runtime_sha256": rh, "command_sha256": ch,
                }),
                "runtime_sha256": rh,
                "command_sha256": ch,
                "outcome": "success" if complete else "incomplete",
                "execution_state": "EXECUTED",
                "expected_methods": len(methods),
                "observed_cases": len(found),
                "failures": sum(x["failure"] for x in found),
                "errors": sum(x["error"] for x in found),
                "skipped": sum(x["skipped"] for x in found),
                "source_sha": source_sha,
                "workflow_run_id": int(run_id),
                "workflow_run_attempt": int(run_attempt),
                "junit_sha256": digest_json(report_hashes),
            }
            record["integrity_sha256"] = E.record_integrity(record)
            records.append(record)
    manifest = {
        "schema": 1,
        "source_sha": source_sha,
        "workflow_run_id": int(run_id),
        "workflow_run_attempt": int(run_attempt),
        "shard": "android-instrumentation",
        "scope": scope,
        "runtime": runtime,
        "command": command,
        "records": records,
        "unit_states": list(states.values()),
        "junit_summary": case_summary(cases),
        "junit_sha256": digest_json(report_hashes),
        "report_hashes": report_hashes,
        "execution_state": "EXECUTED" if cases else "NOT_EXECUTED",
    }
    manifest["integrity_sha256"] = digest_json(manifest)
    return manifest


def verify_junit_set(cases, expected, label):
    summary = case_summary(cases)
    actual = set(summary["case_ids"])
    if summary["tests"] == 0:
        raise ValueError(f"{label}: no JUnit test cases found")
    if summary["failures"] or summary["errors"] or summary["skipped"]:
        raise ValueError(f"{label}: failures={summary['failures']} errors={summary['errors']} skipped={summary['skipped']}")
    if len(cases) != len(actual):
        raise ValueError(f"{label}: duplicate JUnit test case identifiers detected")
    if actual != expected:
        missing = sorted(expected - actual)[:8]
        extra = sorted(actual - expected)[:8]
        raise ValueError(f"{label}: test case inventory mismatch; missing={missing}, extra={extra}")
    return summary


def verify_android_manifest(manifest, inventory, source_sha, run_id, run_attempt, scope, package_filter, junit_root, pr_head_sha=None):
    if not valid_integrity(manifest):
        raise ValueError("Android AVL manifest integrity mismatch")
    if pr_head_sha and manifest.get("pr_head_sha") != pr_head_sha:
        raise ValueError("Android AVL PR-head provenance mismatch")
    if (manifest.get("source_sha") != source_sha or
        str(manifest.get("workflow_run_id")) != str(run_id) or
        str(manifest.get("workflow_run_attempt")) != str(run_attempt) or
        manifest.get("shard") != "android-instrumentation" or
        manifest.get("scope") != scope):
        raise ValueError("Android AVL source/run/attempt/scope provenance mismatch")
    cases, report_hashes = junit_cases(junit_root)
    summary = case_summary(cases)
    if digest_json(manifest.get("junit_summary")) != digest_json(summary):
        raise ValueError("Android AVL manifest JUnit summary does not match downloaded XML")
    if (manifest.get("report_hashes") != report_hashes or
        manifest.get("junit_sha256") != digest_json(report_hashes)):
        raise ValueError("Android AVL JUnit report hashes do not match downloaded XML")
    groups = _test_groups(inventory["units"], android=True)
    if manifest.get("command", {}).get("package_filter", "") != package_filter:
        raise ValueError("Android command package selector does not match the workflow-selected scope")
    selected = {
        name: methods for name, methods in groups.items()
        if not package_filter or name.startswith(package_filter + ".")
    }
    if scope in ("full", "full-main"):
        selected = groups
    if summary["tests"] == 0:
        raise ValueError("Android JUnit XML contains no test cases")
    verify_junit_set(cases, {
        (name, method["method"])
        for name, methods in selected.items() for method in methods
    }, "Android instrumentation")
    record_list = manifest.get("records", [])
    records = {x.get("class"): x for x in record_list}
    if len(records) != len(record_list):
        raise ValueError("Android evidence contains duplicate class records")
    if set(records) != set(selected):
        raise ValueError("Android evidence class set does not match selected instrumentation scope")
    runtime, command = manifest.get("runtime"), manifest.get("command")
    if not isinstance(runtime, dict) or not isinstance(command, dict):
        raise ValueError("Android evidence runtime or command descriptor missing")
    for relative, expected_hash in command.get("runner_inputs", {}).items():
        tracked = Path(relative)
        actual_hash = digest(tracked.read_bytes()) if tracked.is_file() else "missing"
        if actual_hash != expected_hash:
            raise ValueError(f"Android command input fingerprint mismatch: {relative}")
    if str(runtime.get("android_api")) != "34" or str(runtime.get("android_abi")) != "x86_64":
        raise ValueError("Android evidence runtime does not match the required API 34 x86_64 emulator")
    if runtime.get("emulator_sdk") not in ("34", "unavailable"):
        raise ValueError("Observed emulator SDK differs from the required Android API 34")
    if runtime.get("emulator_arch") not in ("x86_64", "unavailable"):
        raise ValueError("Observed emulator ABI differs from the required x86_64 ABI")
    rh, ch = E.sha256_json(runtime), E.sha256_json(command)
    cases_by_class = defaultdict(list)
    for case in cases:
        cases_by_class[case["class"]].append(case)
    for classname, methods in selected.items():
        record = records[classname]
        if record.get("integrity_sha256") != E.record_integrity(record):
            raise ValueError(f"Android class evidence integrity mismatch: {classname}")
        if (record.get("outcome") != "success" or record.get("execution_state") != "EXECUTED" or
            record.get("expected_methods") != len(methods) or
            record.get("observed_cases") != len(cases_by_class.get(classname, [])) or
            len(record.get("test_ids", [])) != len(methods) or
            set(record.get("test_ids", [])) != {x["test_id"] for x in methods} or
            any(record.get(k, 0) for k in ("failures", "errors", "skipped")) or
            record.get("source_sha") != source_sha or
            str(record.get("workflow_run_id")) != str(run_id) or
            str(record.get("workflow_run_attempt")) != str(run_attempt) or
            record.get("runtime_sha256") != rh or record.get("command_sha256") != ch):
            raise ValueError(f"Android class provenance/outcome mismatch: {classname}")
        expected_fp = E.sha256_json({
            "schema": 1, "class": classname, "methods": methods,
            "runtime_sha256": rh, "command_sha256": ch,
        })
        if record.get("fingerprint") != expected_fp:
            raise ValueError(f"Android class fingerprint mismatch: {classname}")
        method_results = {x.get("test_id"): x for x in record.get("method_results", [])}
        if len(method_results) != len(record.get("method_results", [])) or set(method_results) != {x["test_id"] for x in methods}:
            raise ValueError(f"Android method result set mismatch: {classname}")
        for method in methods:
            item = method_results[method["test_id"]]
            expected = E.sha256_json({
                "test_id": method["test_id"],
                "source_fingerprint": method["source_fingerprint"],
                "runtime_sha256": rh,
                "command_sha256": ch,
            })
            if (item.get("fingerprint") != expected or item.get("outcome") != "success" or
                item.get("observed_cases", 0) < 1 or
                any(item.get(k, 0) for k in ("failures", "errors", "skipped"))):
                raise ValueError(f"Android method fingerprint/outcome mismatch: {classname}#{method['method']}")
    state_list = manifest.get("unit_states", [])
    state_map = {x.get("unit_id"): x for x in state_list}
    if len(state_map) != len(state_list):
        raise ValueError("Android manifest contains duplicate unit-state entries")
    for classname, methods in groups.items():
        is_selected = classname in selected
        for method in methods:
            state = state_map.get(method["test_id"], {})
            expected_state = "TESTED" if is_selected else "UNTESTED"
            expected_execution = "EXECUTED" if is_selected else "NOT_EXECUTED"
            if state.get("verification_state") != expected_state or state.get("execution_state") != expected_execution:
                raise ValueError(f"Android unit state mismatch: {classname}#{method['method']}")
    expected_ids = {m["test_id"] for methods in groups.values() for m in methods}
    state_ids = {x.get("unit_id") for x in manifest.get("unit_states", [])}
    if state_ids != expected_ids:
        raise ValueError("Android manifest does not report every inventoried instrumentation method")
    return summary


def consolidate(args):
    inventory = load_inventory(args.inventory)
    units = inventory["units"]
    jvm_groups = _test_groups(units, android=False)
    android_groups = _test_groups(units, android=True)
    jvm_expected = expected_cases(units, android=False)
    android_expected = expected_cases(units, android=True)
    jvm_verified, shard_meta, problems = verify_jvm_shards(
        args.jvm_root, inventory, args.source_sha, args.branch_run_id, args.branch_run_attempt
    )
    if problems:
        raise ValueError("JVM AVL evidence rejected: " + "; ".join(problems))
    debug_cases, debug_hashes = junit_cases(Path(args.jvm_root) / "test-results/testDebugUnitTest")
    release_cases, release_hashes = junit_cases(Path(args.release_junit_root))
    debug_summary = verify_junit_set(debug_cases, jvm_expected, "Debug JVM suite")
    release_summary = verify_junit_set(release_cases, jvm_expected, "Release full-suite safety")
    if set(debug_summary["case_ids"]) != set(release_summary["case_ids"]):
        raise ValueError("Debug and Release JVM suites did not execute identical test cases")
    android_required = args.instrumentation_scope not in ("none", "not-required")
    android_evidence_path = Path(args.android_evidence) if args.android_evidence else None
    if android_evidence_path and android_evidence_path.is_file():
        android_manifest = json.loads(android_evidence_path.read_text(encoding="utf-8"))
        android_summary = verify_android_manifest(
            android_manifest, inventory, args.source_sha, args.instrumentation_run_id,
            args.instrumentation_run_attempt, args.instrumentation_scope, args.instrumentation_package, args.android_junit_root, args.pr_head_sha
        )
    elif android_required:
        raise ValueError("Android instrumentation was required but its runtime-bound evidence artifact is missing")
    else:
        android_summary = case_summary([])
        android_manifest = {
            "schema": 1, "source_sha": args.source_sha,
            "workflow_run_id": int(args.instrumentation_run_id),
            "workflow_run_attempt": int(args.instrumentation_run_attempt),
            "shard": "android-instrumentation", "scope": args.instrumentation_scope,
            "runtime": None, "command": None, "records": [], "junit_summary": android_summary,
            "unit_states": [{
                "unit_id": unit["id"], "path": unit.get("path"), "kind": "test-method",
                "verification_state": "UNTESTED", "execution_state": "NOT_EXECUTED",
                "coverage_scope": "android-instrumentation",
            } for unit in units if unit.get("kind") == "test-method" and "/src/androidTest/" in unit.get("path", "")],
            "execution_state": "NOT_EXECUTED",
        }
        android_manifest["integrity_sha256"] = digest_json(android_manifest)
    test_states = {}
    for classname, info in jvm_verified.items():
        record = info["record"]
        execution = record.get("execution_state", "EXECUTED")
        for item in record["method_results"]:
            test_states[item["test_id"]] = (
                "TESTED", execution
            )
    for item in android_manifest["unit_states"]:
        test_states[item["unit_id"]] = (
            item["verification_state"], item["execution_state"]
        )
    consumers = defaultdict(list)
    for unit in units:
        if unit.get("kind") == "test-method":
            for path in unit.get("dependency_paths", [unit.get("path", "")]):
                consumers[path].append(unit["id"])
    unit_states = []
    for unit in units:
        uid, path = unit.get("id"), unit.get("path")
        dependent = consumers.get(path, [])
        outcomes = [test_states.get(test_id, ("UNTESTED", "NOT_EXECUTED")) for test_id in dependent]
        if outcomes and all(x[0] == "TESTED" for x in outcomes):
            dependency_state = "TESTED"
            dependency_execution = "CACHED" if all(x[1] == "CACHED" for x in outcomes) else "EXECUTED"
        elif any(x[0] == "INVALIDATED" for x in outcomes):
            dependency_state, dependency_execution = "INVALIDATED", "FAILED"
        else:
            dependency_state = "UNTESTED"
            dependency_execution = "NOT_COVERED" if not outcomes else "NOT_EXECUTED"

        kind = unit.get("kind")
        if kind == "test-method":
            state, execution = test_states.get(uid, ("UNTESTED", "NOT_EXECUTED"))
            dependency_state, dependency_execution = state, execution
            basis = "CLASS_ATOMIC_METHOD_EVIDENCE"
            independently_testable = False
        elif unit.get("independently_testable") is False:
            # Declaration inventory is not proof that the declaration itself ran.
            # Preserve dependent-test evidence separately instead of promoting
            # classes/functions/properties/XML nodes to independently TESTED.
            state, execution = "UNTESTED", "NOT_INDEPENDENTLY_TESTABLE"
            basis = "DECLARATION_INVENTORY_ONLY"
            independently_testable = False
        else:
            state, execution = dependency_state, dependency_execution
            basis = "DEPENDENCY_TEST_EVIDENCE" if outcomes else "NO_DEPENDENT_TEST_EVIDENCE"
            independently_testable = unit.get("independently_testable")
        unit_states.append({
            "unit_id": uid, "path": path, "kind": kind,
            "category": unit.get("category"), "fingerprint": unit.get("fingerprint"),
            "verification_state": state, "execution_state": execution,
            "dependency_verification_state": dependency_state,
            "dependency_execution_state": dependency_execution,
            "independently_testable": independently_testable,
            "verification_basis": basis,
        })
    counts = defaultdict(int)
    execution_counts = defaultdict(int)
    for item in unit_states:
        counts[item["verification_state"]] += 1
        execution_counts[item["execution_state"]] += 1
    output = {
        "schema": 1,
        "source_sha": args.source_sha,
        "provenance": {
            "branch_ci_run_id": int(args.branch_run_id),
            "branch_ci_run_attempt": int(args.branch_run_attempt),
            "instrumentation_run_id": int(args.instrumentation_run_id),
            "instrumentation_run_attempt": int(args.instrumentation_run_attempt),
            "instrumentation_scope": args.instrumentation_scope,
            "pr_head_sha": args.pr_head_sha or None,
            "tested_commit_sha": args.source_sha,
        },
        "inventory": {
            "file_count": inventory.get("file_count"),
            "unit_count": len(units),
            "dependency_edge_count": len(inventory.get("edges", [])),
            "dependency_graph_sha256": inventory.get("dependency_graph_sha256"),
            "uncertain_files": inventory.get("uncertain_files", []),
            "ambiguous_test_files": inventory.get("ambiguous_test_files", []),
            "selection_mode": inventory.get("_plan", {}).get("selection_mode"),
            "changed_paths": inventory.get("_plan", {}).get("changed_paths", []),
            "affected_paths": inventory.get("_plan", {}).get("affected_paths", []),
            "deleted_paths": inventory.get("_plan", {}).get("deleted_paths", []),
            "renamed_paths": inventory.get("_plan", {}).get("renamed_paths", []),
            "deleted_units": inventory.get("_plan", {}).get("deleted_units", []),
            "renamed_units": inventory.get("_plan", {}).get("renamed_units", []),
        },
        "jvm": {
            "debug": debug_summary,
            "release_full_suite_safety": {**release_summary, "status": "PASSED"},
            "shards": shard_meta,
            "verified_class_count": len(jvm_verified),
            "expected_class_count": len(jvm_groups),
            "evidence_records": [info["record"] for _, info in sorted(jvm_verified.items())],
            "debug_report_sha256": digest_json(debug_hashes),
            "release_report_sha256": digest_json(release_hashes),
        },
        "android_instrumentation": {
            "status": "PASSED" if android_required and android_summary["tests"] else ("NOT_REQUIRED" if not android_required else "FAILED_OR_MISSING"),
            "summary": android_summary,
            "manifest": android_manifest,
        },
        "unit_states": unit_states,
        "state_counts": dict(sorted(counts.items())),
        "execution_state_counts": dict(sorted(execution_counts.items())),
        "full_suite_safety": {
            "release_suite": "PASSED",
            "debug_release_case_sets_identical": True,
            "android_instrumentation": "PASSED" if android_required and android_summary["tests"] else ("NOT_REQUIRED" if not android_required else "FAILED"),
        },
    }
    output["integrity_sha256"] = digest_json(output)
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(output, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return {
        "files": output["inventory"]["file_count"],
        "units": len(units),
        "jvm_tests": debug_summary["tests"],
        "release_tests": release_summary["tests"],
        "android_tests": android_summary["tests"],
        "verified_classes": len(jvm_verified),
        "state_counts": dict(counts),
        "output": str(args.output),
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--inventory", required=True)
    parser.add_argument("--jvm-root", required=True)
    parser.add_argument("--release-junit-root", required=True)
    parser.add_argument("--android-junit-root", required=True)
    parser.add_argument("--android-evidence", default="")
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--pr-head-sha", default="")
    parser.add_argument("--branch-run-id", required=True)
    parser.add_argument("--branch-run-attempt", required=True)
    parser.add_argument("--instrumentation-run-id", required=True)
    parser.add_argument("--instrumentation-run-attempt", required=True)
    parser.add_argument("--instrumentation-scope", default="full")
    parser.add_argument("--instrumentation-package", default="")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(consolidate(args), indent=2, sort_keys=True))
    except (OSError, ValueError, KeyError, TypeError, ET.ParseError, json.JSONDecodeError) as exc:
        print(f"AVL consolidation rejected: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
