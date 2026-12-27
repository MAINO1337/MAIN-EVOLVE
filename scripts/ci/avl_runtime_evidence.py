"""Runtime-bound, class-atomic evidence for the MAINO EVOLVE AVL.

GitHub Checks created by the trusted main-branch workflow are the durable
provenance authority. A class is the smallest execution atom: JUnit lifecycle,
fixtures and static state make individual methods unsafe to assume independent.
"""
from __future__ import annotations
import hashlib
import json
import os
import re
import subprocess
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

SCHEMA = 1
SHARD_COMMANDS = {
    "automation": {
        "task": ":app:testDebugUnitTest",
        "package_filter": "com.maino.evolve.automation.*",
        "mode": "exact-class-selectors",
    },
    "data": {
        "task": ":app:testDebugUnitTest",
        "package_filter": "com.maino.evolve.data.*",
        "mode": "exact-class-selectors",
    },
    "engine": {
        "task": ":app:testDebugUnitTest",
        "package_filter": "com.maino.evolve.engine.*",
        "mode": "exact-class-selectors",
    },
    "observer-terminal": {
        "task": ":app:testDebugUnitTest",
        "package_filter": (
            "com.maino.evolve.observer.*",
            "com.maino.evolve.terminal.*",
            "com.maino.evolve.network.*",
        ),
        "mode": "exact-class-selectors",
    },
    "gradle-check": {
        "task": ":app:testReleaseUnitTest",
        "package_filter": "*",
        "mode": "full-suite-safety",
    },
}

def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True)

def sha256_bytes(value):
    return hashlib.sha256(value).hexdigest()

def sha256_json(value):
    return sha256_bytes(canonical(value).encode("utf-8"))

def _command_version(command):
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=15, check=False)
        text = (result.stdout + "\n" + result.stderr).strip()
        return text.splitlines()[0].strip() if text else "unavailable"
    except (OSError, subprocess.TimeoutExpired):
        return "unavailable"

def parse_gradle_version(output):
    match = re.search(r"(?m)^Gradle\s+([^\s]+)", output or "")
    return match.group(1) if match else "unavailable"

def _gradle_version():
    try:
        result = subprocess.run(["gradle", "--version"], capture_output=True,
                                text=True, timeout=20, check=False)
        return parse_gradle_version(result.stdout + "\n" + result.stderr)
    except (OSError, subprocess.TimeoutExpired):
        return "unavailable"

def runtime_descriptor(shard, env=None, root=None):
    env = dict(os.environ if env is None else env)
    root = Path(root) if root else Path.cwd()
    java = env.get("JAVA_VERSION") or _command_version(["java", "-version"])
    gradle = env.get("GRADLE_VERSION") or _gradle_version()
    wrapper = root / "gradle/wrapper/gradle-wrapper.properties"
    wrapper_hash = sha256_bytes(wrapper.read_bytes()) if wrapper.is_file() else "missing"
    wrapper_jar = root / "gradle/wrapper/gradle-wrapper.jar"
    wrapper_jar_hash = sha256_bytes(wrapper_jar.read_bytes()) if wrapper_jar.is_file() else "missing"
    wrapper_script = root / "gradlew"
    wrapper_script_hash = sha256_bytes(wrapper_script.read_bytes()) if wrapper_script.is_file() else "missing"
    app_gradle = root / "app/build.gradle.kts"
    compile_sdk = None
    if app_gradle.is_file():
        match = re.search(r"\bcompileSdk\s*=\s*(\d+)", app_gradle.read_text(errors="replace"))
        compile_sdk = int(match.group(1)) if match else None
    return {
        "schema": SCHEMA,
        "runner_os": env.get("RUNNER_OS", "local"),
        "runner_arch": env.get("RUNNER_ARCH", "unknown"),
        "runner_image": env.get("ImageOS", "unspecified"),
        "runner_image_version": env.get("ImageVersion", "unspecified"),
        "java": java,
        "gradle": gradle,
        "gradle_wrapper_sha256": wrapper_hash,
        "gradle_wrapper_jar_sha256": wrapper_jar_hash,
        "gradle_wrapper_script_sha256": wrapper_script_hash,
        "android_compile_sdk": compile_sdk,
        "shard": shard,
    }

def command_descriptor(shard, root=None):
    root = Path(root) if root else Path(__file__).resolve().parents[2]
    if shard not in SHARD_COMMANDS:
        raise ValueError("Unknown AVL shard: " + str(shard))
    config = SHARD_COMMANDS[shard]
    return {
        "schema": SCHEMA,
        "runner": "Gradle Test / JUnit4",
        "task": config["task"],
        "filter_mode": config["mode"],
        "package_filter": config["package_filter"],
        "flags": ["--build-cache", "--parallel", "--max-workers=2", "--stacktrace", "--console=plain"],
        "runner_inputs": {
            path: sha256_bytes((root / path).read_bytes()) if (root / path).is_file() else "missing"
            for path in (
                "scripts/ci/run-jvm-test-shard.sh",
                "scripts/ci/run_gradle_with_recovery.py",
                "scripts/ci/validate-jvm-test-shards.sh",
                ".github/workflows/branch-ci.yml",
            )
        },
        "shard": shard,
    }

def _matches_package(package, package_filter):
    if package_filter == "*":
        return True
    filters = package_filter if isinstance(package_filter, tuple) else (package_filter,)
    for item in filters:
        prefix = item[:-2] if item.endswith(".*") else item
        if package == prefix or package.startswith(prefix + "."):
            return True
    return False

def shard_for_classname(class_name):
    package = class_name.rpartition(".")[0]
    for shard, config in SHARD_COMMANDS.items():
        if shard != "gradle-check" and _matches_package(package, config["package_filter"]):
            return shard
    return "unassigned"

def shard_for_test_unit(unit):
    if "/src/androidTest/" in unit.get("path", ""):
        return "android-instrumentation"
    return shard_for_classname(unit.get("name", "").split("#", 1)[0])

def class_groups(test_units):
    groups = defaultdict(list)
    for unit in test_units:
        if unit.get("kind") != "test-method" or "/src/androidTest/" in unit.get("path", ""):
            continue
        name = unit.get("name", "")
        if "#" not in name:
            continue
        class_name, method_name = name.rsplit("#", 1)
        groups[class_name].append({
            "test_id": unit["id"],
            "method": method_name,
            "source_fingerprint": unit["fingerprint"],
            "path": unit["path"],
            "dependency_paths": unit.get("dependency_paths", [unit["path"]]),
        })
    return {name: sorted(items, key=lambda x: x["method"]) for name, items in groups.items()}

def class_fingerprint(class_name, methods, runtime, command):
    return sha256_json({
        "schema": SCHEMA,
        "class": class_name,
        "methods": methods,
        "runtime_sha256": sha256_json(runtime),
        "command_sha256": sha256_json(command),
    })

def record_integrity(record):
    clean = {k: v for k, v in record.items() if k != "integrity_sha256"}
    return sha256_json(clean)

def evidence_unit_states(all_units, shard, records):
    groups = {name: methods for name, methods in class_groups(all_units).items()
              if shard_for_classname(name) == shard}
    by_class = {record.get("class"): record for record in records}
    test_states = {}
    path_consumers = defaultdict(list)
    for classname, methods in groups.items():
        record = by_class.get(classname)
        if record and record.get("outcome") == "success":
            state = "TESTED"
            execution = record.get("execution_state", "EXECUTED")
        elif record:
            state, execution = "INVALIDATED", "FAILED"
        else:
            state, execution = "UNTESTED", "NOT_EXECUTED"
        for method in methods:
            test_states[method["test_id"]] = (state, execution)
            for path in method.get("dependency_paths", [method["path"]]):
                path_consumers[path].append((state, execution, classname))
    result = []
    for unit in all_units:
        path = unit.get("path")
        if unit.get("kind") == "test-method":
            owner = shard_for_test_unit(unit)
            if owner != shard:
                state, execution, scope = "UNTESTED", "NOT_EXECUTED", owner
            else:
                state, execution = test_states.get(unit["id"], ("UNTESTED", "NOT_EXECUTED"))
                scope = shard
        else:
            consumers = path_consumers.get(path, [])
            if consumers and all(item[0] == "TESTED" for item in consumers):
                state = "TESTED"
                execution = "CACHED" if all(item[1] == "CACHED" for item in consumers) else "EXECUTED"
            elif any(item[0] == "INVALIDATED" for item in consumers):
                state = "INVALIDATED"
                execution = "FAILED"
            elif consumers:
                state, execution = "UNTESTED", "NOT_EXECUTED"
            else:
                state, execution = "UNTESTED", "NOT_COVERED"
            scope = shard
        result.append({"unit_id": unit.get("id"), "path": path, "kind": unit.get("kind"),
                       "verification_state": state, "execution_state": execution,
                       "coverage_scope": scope})
    return result

def build_evidence(test_units, junit_root, shard, runtime, command, source_sha, run_id, run_attempt, baseline=None):
    groups = class_groups(test_units)
    report_files = sorted(Path(junit_root).rglob("TEST-*.xml"))
    if not report_files:
        raise ValueError("No JUnit XML reports found; refusing to create passing evidence")
    observed = defaultdict(list)
    report_hashes = []
    for path in report_files:
        raw = path.read_bytes()
        report_hashes.append((path.as_posix(), sha256_bytes(raw)))
        root = ET.fromstring(raw)
        suites = [root] if root.tag == "testsuite" else list(root.iter("testsuite"))
        for suite in suites:
            for case in suite.findall("testcase"):
                classname = case.attrib.get("classname")
                if not classname:
                    continue
                skipped = case.find("skipped") is not None
                failed = case.find("failure") is not None
                errored = case.find("error") is not None
                observed[classname].append({
                    "name": case.attrib.get("name", ""),
                    "skipped": skipped,
                    "failure": failed,
                    "error": errored,
                })
    runtime_hash, command_hash = sha256_json(runtime), sha256_json(command)
    prior = {}
    for item in (baseline or {}).get("records", []):
        record, trusted = item.get("record", {}), item.get("trusted_check", {})
        methods = groups.get(record.get("class"), [])
        if methods and verify_class_record(record, trusted, runtime, command, methods):
            prior[record.get("class")] = record
    records = []
    for classname, methods in sorted(groups.items()):
        package = classname.rpartition(".")[0]
        cfg = SHARD_COMMANDS[shard]["package_filter"]
        allowed = _matches_package(package, cfg)
        if not allowed:
            continue
        cases = observed.get(classname, [])
        expected = {x["method"] for x in methods}
        if not cases:
            cached = prior.get(classname)
            current_fingerprint = class_fingerprint(classname, methods, runtime, command)
            if cached and cached.get("fingerprint") == current_fingerprint:
                carried = dict(cached)
                carried["evidence_origin"] = cached.get("evidence_origin") or {
                    "source_sha": cached.get("source_sha"),
                    "workflow_run_id": cached.get("workflow_run_id"),
                    "workflow_run_attempt": cached.get("workflow_run_attempt"),
                    "execution_state": cached.get("execution_state", "EXECUTED"),
                }
                carried["carried_from"] = {
                    "source_sha": cached.get("source_sha"),
                    "workflow_run_id": cached.get("workflow_run_id"),
                    "workflow_run_attempt": cached.get("workflow_run_attempt"),
                }
                carried["source_sha"] = source_sha
                carried["workflow_run_id"] = int(run_id)
                carried["workflow_run_attempt"] = int(run_attempt)
                carried["execution_state"] = "CACHED"
                carried["integrity_sha256"] = record_integrity(carried)
                records.append(carried)
            continue
        by_method = defaultdict(list)
        for case in cases:
            by_method[re.sub(r"\[\d+\]$", "", case["name"])].append(case)
        method_results = []
        for method in methods:
            method_cases = by_method.get(method["method"], [])
            method_failures = sum(x["failure"] for x in method_cases)
            method_errors = sum(x["error"] for x in method_cases)
            method_skipped = sum(x["skipped"] for x in method_cases)
            method_outcome = "success" if method_cases and not method_failures and not method_errors and not method_skipped else "incomplete"
            method_results.append({
                "test_id": method["test_id"],
                "method": method["method"],
                "fingerprint": sha256_json({
                    "test_id": method["test_id"],
                    "source_fingerprint": method["source_fingerprint"],
                    "runtime_sha256": runtime_hash,
                    "command_sha256": command_hash,
                }),
                "outcome": method_outcome,
                "observed_cases": len(method_cases),
                "failures": method_failures,
                "errors": method_errors,
                "skipped": method_skipped,
            })
        failures = sum(x["failure"] for x in cases)
        errors = sum(x["error"] for x in cases)
        skipped = sum(x["skipped"] for x in cases)
        outcome = "success" if len(expected) == len(methods) and all(x["outcome"] == "success" for x in method_results) and not failures and not errors and not skipped else "incomplete"
        record = {
            "schema": SCHEMA,
            "class": classname,
            "test_ids": [x["test_id"] for x in methods],
            "method_results": method_results,
            "fingerprint": class_fingerprint(classname, methods, runtime, command),
            "runtime_sha256": runtime_hash,
            "command_sha256": command_hash,
            "outcome": outcome,
            "execution_state": "EXECUTED",
            "evidence_origin": {
                "source_sha": source_sha,
                "workflow_run_id": int(run_id),
                "workflow_run_attempt": int(run_attempt),
                "execution_state": "EXECUTED",
            },
            "expected_methods": len(methods),
            "observed_cases": len(cases),
            "failures": failures,
            "errors": errors,
            "skipped": skipped,
            "source_sha": source_sha,
            "workflow_run_id": int(run_id),
            "workflow_run_attempt": int(run_attempt),
            "shard": shard,
            "junit_sha256": sha256_json(report_hashes),
        }
        record["integrity_sha256"] = record_integrity(record)
        records.append(record)
    manifest = {
        "schema": SCHEMA,
        "source_sha": source_sha,
        "workflow_run_id": int(run_id),
        "workflow_run_attempt": int(run_attempt),
        "shard": shard,
        "runtime": runtime,
        "command": command,
        "records": records,
        "unit_states": evidence_unit_states(test_units, shard, records),
    }
    manifest["integrity_sha256"] = sha256_json(manifest)
    return manifest

def trusted_record_provenance(record, trusted_check):
    if record.get("integrity_sha256") != record_integrity(record):
        return False
    if record.get("outcome") != "success" or record.get("failures") or record.get("errors") or record.get("skipped"):
        return False
    execution_state = record.get("execution_state", "EXECUTED")
    if execution_state not in ("EXECUTED", "CACHED"):
        return False
    if execution_state == "CACHED" and not isinstance(record.get("evidence_origin"), dict):
        return False
    method_results = record.get("method_results")
    if (not isinstance(method_results, list) or
        len(method_results) != record.get("expected_methods") or
        {x.get("test_id") for x in method_results} != set(record.get("test_ids", [])) or
        any(x.get("outcome") != "success" or x.get("failures") or x.get("errors") or x.get("skipped") for x in method_results)):
        return False
    if not isinstance(trusted_check, dict):
        return False
    required = {
        "app_slug": "github-actions",
        "check_conclusion": "success",
        "check_title": "AVL evidence manifest v1",
        "workflow_event": "push",
        "workflow_branch": "main",
        "workflow_conclusion": "success",
        "workflow_head_sha": record.get("source_sha"),
        "workflow_id_matches": True,
        "manifest_integrity_valid": True,
    }
    return all(trusted_check.get(k) == v for k, v in required.items())

def verify_class_record(record, trusted_check, runtime, command, methods):
    if not verify_trusted_record(record, trusted_check, runtime, command):
        return False
    results = {item.get("test_id"): item for item in record.get("method_results", [])}
    runtime_hash, command_hash = sha256_json(runtime), sha256_json(command)
    for method in methods:
        result = results.get(method["test_id"])
        expected = sha256_json({
            "test_id": method["test_id"],
            "source_fingerprint": method["source_fingerprint"],
            "runtime_sha256": runtime_hash,
            "command_sha256": command_hash,
        })
        if not result or result.get("fingerprint") != expected:
            return False
    return True

def verify_trusted_record(record, trusted_check, runtime, command):
    return (trusted_record_provenance(record, trusted_check) and
            record.get("runtime_sha256") == sha256_json(runtime) and
            record.get("command_sha256") == sha256_json(command))

def unit_verification_states(all_units, selected_classes, cached_classes, shard):
    class_states = {}
    path_consumers = defaultdict(list)
    for item in cached_classes:
        class_states.update({test_id: ("TESTED", "CACHED") for test_id in item["test_ids"]})
        for path in item.get("dependency_paths", []):
            path_consumers[path].append(("TESTED", "CACHED", item["class"]))
    for item in selected_classes:
        state = item["verification_state"]
        class_states.update({test_id: (state, "PENDING") for test_id in item["test_ids"]})
        for path in item.get("dependency_paths", []):
            path_consumers[path].append((state, "PENDING", item["class"]))
    result = []
    for unit in all_units:
        if unit.get("kind") == "test-method":
            owner = shard_for_test_unit(unit)
            if owner != shard:
                state, execution, scope = "UNTESTED", "NOT_EXECUTED", owner
            else:
                state, execution = class_states.get(unit["id"], ("UNTESTED", "NOT_EXECUTED"))
                scope = shard
        else:
            consumers = path_consumers.get(unit.get("path", []), [])
            if consumers and all(x[0] == "TESTED" for x in consumers):
                state, execution = "TESTED", "CACHED"
            elif any(x[0] == "INVALIDATED" for x in consumers):
                state, execution = "INVALIDATED", "PENDING"
            elif consumers:
                state, execution = "UNTESTED", "PENDING"
            else:
                state, execution = "UNTESTED", "NOT_COVERED"
            scope = shard
        result.append({"unit_id": unit.get("id"), "path": unit.get("path"),
                       "kind": unit.get("kind"), "verification_state": state,
                       "execution_state": execution, "coverage_scope": scope})
    return result

def build_class_plan(test_units, shard, runtime, command, baseline=None, changed_paths=None, uncertain=False, uncertain_paths=None, ambiguous_test_files=None):
    groups = class_groups(test_units)
    cfg = SHARD_COMMANDS[shard]["package_filter"]
    changed_paths = set(changed_paths or [])
    uncertain_paths = set(uncertain_paths or [])
    ambiguous_test_files = set(ambiguous_test_files or [])
    evidence = (baseline or {}).get("records", [])
    reusable = {}
    prior_verified = set()
    for item in evidence:
        record = item.get("record", {})
        trusted = item.get("trusted_check", {})
        if trusted_record_provenance(record, trusted):
            prior_verified.add(record.get("class"))
            methods = groups.get(record.get("class"), [])
            if methods and verify_class_record(record, trusted, runtime, command, methods):
                reusable[(record.get("class"), record.get("fingerprint"))] = record
    selected, cached = [], []
    requires_package_fallback = False
    for classname, methods in sorted(groups.items()):
        package = classname.rpartition(".")[0]
        allowed = _matches_package(package, cfg)
        if not allowed:
            continue
        if any(x["path"] in ambiguous_test_files for x in methods):
            requires_package_fallback = True
        fingerprint = class_fingerprint(classname, methods, runtime, command)
        class_uncertain = uncertain or any(set(x.get("dependency_paths", [x["path"]])) & uncertain_paths for x in methods)
        record = reusable.get((classname, fingerprint)) if not class_uncertain and not any(x["path"] in changed_paths for x in methods) else None
        item = {"class": classname, "fingerprint": fingerprint, "test_ids": [x["test_id"] for x in methods],
                "selector": classname, "atomicity": "class", "method_count": len(methods),
                "dependency_paths": sorted({path for method in methods for path in method.get("dependency_paths", [method["path"]])})}
        if record:
            cached.append({**item, "verification_state": "TESTED", "execution_state": "CACHED"})
        else:
            selected.append({**item, "verification_state": "INVALIDATED" if class_uncertain or classname in prior_verified or any(x["path"] in changed_paths for x in methods) else "UNTESTED",
                             "execution_state": "PENDING"})
    result = {"schema": SCHEMA, "shard": shard, "runtime": runtime, "command": command,
            "selected_classes": selected, "cached_classes": cached,
            "selection_mode": "package-fallback-ambiguous-class-file" if requires_package_fallback else ("conservative-fallback" if uncertain else ("mixed-conservative" if uncertain_paths else "class-atomic-impact")),
            "requires_package_fallback": requires_package_fallback,
            "full_suite_safety": shard == "gradle-check"}
    result["unit_states"] = unit_verification_states(test_units, selected, cached, shard)
    return result

def gradle_test_filters(plan):
    return [item["selector"] for item in plan.get("selected_classes", [])]

def restore_baseline(checks):
    """Validate GitHub-verified check metadata before exposing evidence to the planner."""
    records = []
    for item in checks:
        manifest = item.get("manifest")
        if not isinstance(manifest, dict):
            continue
        expected = manifest.get("integrity_sha256")
        clean = {k: v for k, v in manifest.items() if k != "integrity_sha256"}
        if expected != sha256_json(clean):
            continue
        for record in manifest.get("records", []):
            trusted = item.get("trusted_check", {})
            records.append({"record": record, "trusted_check": trusted})
    return {"schema": SCHEMA, "records": records}
