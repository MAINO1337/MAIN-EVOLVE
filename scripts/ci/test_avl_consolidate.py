import json
import tempfile
import unittest
from argparse import Namespace
from pathlib import Path

import avl_consolidate as C
import avl_runtime_evidence as E


def unit(uid, name, path, fingerprint="source-fp", deps=None):
    return {
        "id": uid, "kind": "test-method", "name": name, "path": path,
        "fingerprint": fingerprint, "dependency_paths": deps or [path],
    }


def write_suite(root, classname, method):
    root = Path(root)
    root.mkdir(parents=True, exist_ok=True)
    (root / ("TEST-" + classname + ".xml")).write_text(
        f'<testsuite tests="1" failures="0" errors="0" skipped="0">'
        f'<testcase classname="{classname}" name="{method}" time="0.01"/>'
        f'</testsuite>', encoding="utf-8"
    )


class AVLConsolidationTests(unittest.TestCase):
    def setUp(self):
        self.units = [
            unit("a1", "com.maino.evolve.automation.CodecTest#reads", "app/src/test/java/CodecTest.kt"),
            unit("d1", "com.maino.evolve.data.RecordTest#reads", "app/src/test/java/RecordTest.kt"),
            unit("e1", "com.maino.evolve.engine.EngineTest#runs", "app/src/test/java/EngineTest.kt",
                 deps=["app/src/test/java/EngineTest.kt", "app/src/main/java/Engine.kt"]),
            unit("o1", "com.maino.evolve.observer.ObserverTest#observes", "app/src/test/java/ObserverTest.kt"),
            unit("i1", "com.maino.evolve.data.DbInstrumentedTest#reads", "app/src/androidTest/java/DbInstrumentedTest.kt"),
            {"id":"engine-file","kind":"file","path":"app/src/main/java/Engine.kt",
             "fingerprint":"engine-file-fp","category":"app-source"},
            {"id":"engine-declaration","kind":"fun","path":"app/src/main/java/Engine.kt",
             "fingerprint":"engine-declaration-fp","independently_testable":False},
        ]
        self.inventory = {
            "schema": 1, "file_count": 6, "unit_count": 7,
            "edges": [{"from":"app/src/test/java/EngineTest.kt","to":"app/src/main/java/Engine.kt","reason":"test-dependency"}],
            "dependency_graph_sha256": "graph", "uncertain_files": [],
            "ambiguous_test_files": [], "units": self.units,
        }
        self.runtime = {"java": "17", "gradle": "8.9", "runner": "ubuntu"}
        self.command = {"task": ":app:testDebugUnitTest", "package_filter": "com.maino.evolve.engine.*"}

    def _record(self, classname, methods, runtime, command, shard, source="abc", run=10, attempt=1):
        rh, ch = E.sha256_json(runtime), E.sha256_json(command)
        method_results = [{
            "test_id": m["test_id"], "method": m["method"],
            "fingerprint": E.sha256_json({
                "test_id": m["test_id"], "source_fingerprint": m["source_fingerprint"],
                "runtime_sha256": rh, "command_sha256": ch,
            }),
            "outcome": "success", "observed_cases": 1,
            "failures": 0, "errors": 0, "skipped": 0,
        } for m in methods]
        record = {
            "schema": 1, "class": classname, "shard": shard,
            "test_ids": [m["test_id"] for m in methods],
            "method_results": method_results,
            "fingerprint": E.class_fingerprint(classname, methods, runtime, command),
            "runtime_sha256": rh, "command_sha256": ch,
            "outcome": "success", "execution_state": "EXECUTED",
            "expected_methods": len(methods), "observed_cases": len(methods),
            "failures": 0, "errors": 0, "skipped": 0,
            "source_sha": source, "workflow_run_id": run,
            "workflow_run_attempt": attempt,
        }
        record["integrity_sha256"] = E.record_integrity(record)
        return record

    def _build_full_fixture(self, root):
        root = Path(root)
        jvm_root = root / "jvm"
        diag = jvm_root / "ci-diagnostics"
        diag.mkdir(parents=True)
        debug = jvm_root / "test-results/testDebugUnitTest"
        release = jvm_root / "test-results/testReleaseUnitTest"
        shard_for = {
            "com.maino.evolve.automation.CodecTest": ("automation", "reads"),
            "com.maino.evolve.data.RecordTest": ("data", "reads"),
            "com.maino.evolve.engine.EngineTest": ("engine", "runs"),
            "com.maino.evolve.observer.ObserverTest": ("observer-terminal", "observes"),
        }
        for classname, (shard, method) in shard_for.items():
            write_suite(debug, classname, method)
            write_suite(release, classname, method)
            methods = E.class_groups(self.units)[classname]
            runtime = {**self.runtime, "shard": shard}
            command = {**E.SHARD_COMMANDS[shard], "task": ":app:testDebugUnitTest"}
            manifest = E.build_evidence(
                self.units, debug, shard, runtime, command, "abc", 10, 1
            )
            (diag / f"avl-evidence-{shard}.json").write_text(
                json.dumps(manifest), encoding="utf-8"
            )
        android_root = root / "android"
        write_suite(android_root, "com.maino.evolve.data.DbInstrumentedTest", "reads")
        env = {
            "RUNNER_OS": "Linux", "RUNNER_ARCH": "X64",
            "JAVA_VERSION": "17", "GRADLE_VERSION": "8.9",
            "ANDROID_API_LEVEL": "34", "ANDROID_ABI": "x86_64",
            "ANDROID_TARGET": "default", "INSTRUMENTATION_PACKAGE": "",
        }
        android = C.build_android_evidence(
            self.inventory, android_root, "abc", 20, 1, "full", env
        )
        android["pr_head_sha"] = "head-abc"
        android["integrity_sha256"] = C.digest_json(C.clean_integrity(android))
        android_path = root / "android-evidence.json"
        android_path.write_text(json.dumps(android), encoding="utf-8")
        inventory_path = root / "inventory.json"
        inventory_path.write_text(json.dumps({"inventory": self.inventory, "plan": {
            "selection_mode": "dependency-impact",
            "changed_paths": ["app/src/main/java/com/maino/evolve/engine/Engine.kt"],
            "affected_paths": ["app/src/main/java/com/maino/evolve/engine/Engine.kt"],
            "deleted_units": [{"unit_id": "deleted-unit", "verification_state": "INVALIDATED"}],
            "renamed_units": [{"unit_id": "renamed-unit", "renamed_to": "New.kt", "verification_state": "INVALIDATED"}],
        }}), encoding="utf-8")
        return Namespace(
            inventory=str(inventory_path), jvm_root=str(jvm_root),
            release_junit_root=str(release), android_junit_root=str(android_root),
            android_evidence=str(android_path), source_sha="abc",
            branch_run_id="10", branch_run_attempt="1",
            instrumentation_run_id="20", instrumentation_run_attempt="1",
            instrumentation_scope="full", instrumentation_package="", pr_head_sha="head-abc",
            output=str(root / "consolidated.json"),
        )

    def test_record_verification_rejects_runtime_change(self):
        classname = "com.maino.evolve.engine.EngineTest"
        methods = E.class_groups(self.units)[classname]
        manifest = {"shard": "engine", "runtime": self.runtime, "command": self.command}
        record = self._record(classname, methods, self.runtime, self.command, "engine")
        ok, _ = C.verify_jvm_record(record, manifest, classname, methods, "abc", 10, 1)
        self.assertTrue(ok)
        changed = {**manifest, "runtime": {**self.runtime, "java": "21"}}
        ok, reason = C.verify_jvm_record(record, changed, classname, methods, "abc", 10, 1)
        self.assertFalse(ok)
        self.assertEqual(reason, "class-fingerprint-mismatch")

    def test_record_verification_rejects_tampered_method_fingerprint(self):
        classname = "com.maino.evolve.engine.EngineTest"
        methods = E.class_groups(self.units)[classname]
        manifest = {"shard": "engine", "runtime": self.runtime, "command": self.command}
        record = self._record(classname, methods, self.runtime, self.command, "engine")
        record["method_results"][0]["fingerprint"] = "tampered"
        record["integrity_sha256"] = E.record_integrity(record)
        ok, reason = C.verify_jvm_record(record, manifest, classname, methods, "abc", 10, 1)
        self.assertFalse(ok)
        self.assertEqual(reason, "method-fingerprint-or-outcome-mismatch")

    def test_manifest_integrity_rejects_corruption(self):
        manifest = {"schema": 1, "records": []}
        manifest["integrity_sha256"] = C.digest_json(manifest)
        self.assertTrue(C.valid_integrity(manifest))
        manifest["records"].append({"outcome": "success"})
        self.assertFalse(C.valid_integrity(manifest))

    def test_android_evidence_marks_successful_test_as_tested(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            write_suite(junit, "com.maino.evolve.data.DbInstrumentedTest", "reads")
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"RUNNER_OS": "Linux", "JAVA_VERSION": "17", "GRADLE_VERSION": "8.9",
                 "ANDROID_API_LEVEL": "34", "ANDROID_ABI": "x86_64"}
            )
            state = next(x for x in manifest["unit_states"] if x["unit_id"] == "i1")
            self.assertEqual(state["verification_state"], "TESTED")
            self.assertEqual(state["execution_state"], "EXECUTED")
            self.assertTrue(C.valid_integrity(manifest))

    def test_android_skipped_test_is_not_tested(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            junit.mkdir(parents=True, exist_ok=True)
            (junit / "TEST-db.xml").write_text(
                '<testsuite tests="1" failures="0" errors="0" skipped="1">'
                '<testcase classname="com.maino.evolve.data.DbInstrumentedTest" name="reads"><skipped/></testcase>'
                '</testsuite>', encoding="utf-8"
            )
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"JAVA_VERSION": "17", "GRADLE_VERSION": "8.9"}
            )
            state = next(x for x in manifest["unit_states"] if x["unit_id"] == "i1")
            self.assertEqual(state["verification_state"], "INVALIDATED")
            self.assertEqual(manifest["records"][0]["outcome"], "incomplete")

    def test_android_manifest_rejects_changed_emulator_runtime(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            write_suite(junit, "com.maino.evolve.data.DbInstrumentedTest", "reads")
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"JAVA_VERSION": "17", "GRADLE_VERSION": "8.9",
                 "ANDROID_API_LEVEL": "34", "ANDROID_ABI": "x86_64"}
            )
            manifest["runtime"]["android_api"] = "35"
            manifest["integrity_sha256"] = C.digest_json(C.clean_integrity(manifest))
            with self.assertRaisesRegex(ValueError, "required API 34"):
                C.verify_android_manifest(manifest, self.inventory, "abc", 20, 1, "full", "", junit)

    def test_android_manifest_rejects_command_scope_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            write_suite(junit, "com.maino.evolve.data.DbInstrumentedTest", "reads")
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"JAVA_VERSION": "17", "GRADLE_VERSION": "8.9"}
            )
            with self.assertRaisesRegex(ValueError, "package selector"):
                C.verify_android_manifest(manifest, self.inventory, "abc", 20, 1, "full", "com.maino.evolve.ui", junit)

    def test_android_manifest_rejects_runner_input_hash_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            write_suite(junit, "com.maino.evolve.data.DbInstrumentedTest", "reads")
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"JAVA_VERSION": "17", "GRADLE_VERSION": "8.9"}
            )
            manifest["command"]["runner_inputs"]["scripts/ci/android-instrumentation.sh"] = "tampered"
            manifest["integrity_sha256"] = C.digest_json(C.clean_integrity(manifest))
            with self.assertRaisesRegex(ValueError, "command input fingerprint mismatch"):
                C.verify_android_manifest(manifest, self.inventory, "abc", 20, 1, "full", "", junit)

    def test_android_manifest_rejects_forged_unit_state(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            junit = root / "android"
            write_suite(junit, "com.maino.evolve.data.DbInstrumentedTest", "reads")
            manifest = C.build_android_evidence(
                self.inventory, junit, "abc", 20, 1, "full",
                {"JAVA_VERSION": "17", "GRADLE_VERSION": "8.9"}
            )
            manifest["unit_states"][0]["verification_state"] = "UNTESTED"
            manifest["integrity_sha256"] = C.digest_json(C.clean_integrity(manifest))
            with self.assertRaisesRegex(ValueError, "unit state mismatch"):
                C.verify_android_manifest(manifest, self.inventory, "abc", 20, 1, "full", "", junit)

    def test_junit_set_rejects_missing_and_duplicate_cases(self):
        expected = {("x.Test", "one"), ("x.Test", "two")}
        one = [{"class": "x.Test", "method": "one", "failure": False, "error": False, "skipped": False}]
        with self.assertRaises(ValueError):
            C.verify_junit_set(one, expected, "fixture")
        duplicate = one + [dict(one[0])]
        with self.assertRaises(ValueError):
            C.verify_junit_set(duplicate, {("x.Test", "one")}, "fixture")

    def test_network_test_package_is_assigned_to_observer_terminal_shard(self):
        classname = "com.maino.evolve.network.WifiSessionRobolectricTest"
        self.assertEqual(E.shard_for_classname(classname), "observer-terminal")
        self.assertIn("com.maino.evolve.network.*", E.SHARD_COMMANDS["observer-terminal"]["package_filter"])

    def test_robolectric_multi_sdk_variants_are_one_logical_case_with_three_executions(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            classname = "com.maino.evolve.network.WifiSessionRobolectricTest"
            cases = [
                '<testcase classname="' + classname + '" name="sessionPersists[31]" time="0.1"/>',
                '<testcase classname="' + classname + '" name="sessionPersists[33]" time="0.2"/>',
                '<testcase classname="' + classname + '" name="sessionPersists" time="0.3"/>',
            ]
            (root / "TEST-robolectric.xml").write_text(
                '<testsuite tests="3" failures="0" errors="0" skipped="0">' +
                "".join(cases) + '</testsuite>', encoding="utf-8"
            )
            parsed, _ = C.junit_cases(root)
            self.assertEqual(len(parsed), 1)
            self.assertEqual(parsed[0]["method"], "sessionPersists")
            self.assertEqual(parsed[0]["sdk_variants"], ["31", "33", "34"])
            self.assertEqual(parsed[0]["execution_count"], 3)
            summary = C.verify_junit_set(
                parsed, {(classname, "sessionPersists")}, "Robolectric"
            )
            self.assertEqual(summary["tests"], 1)
            self.assertEqual(summary["executions"], 3)

    def test_robolectric_multi_sdk_duplicate_or_missing_variant_fails_closed(self):
        classname = "com.maino.evolve.network.WifiSessionRobolectricTest"
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rows = [
                '<testcase classname="' + classname + '" name="sessionPersists[31]"/>',
                '<testcase classname="' + classname + '" name="sessionPersists[31]"/>',
                '<testcase classname="' + classname + '" name="sessionPersists"/>',
            ]
            (root / "TEST-robolectric.xml").write_text(
                '<testsuite tests="3" failures="0" errors="0" skipped="0">' +
                "".join(rows) + '</testsuite>', encoding="utf-8"
            )
            with self.assertRaisesRegex(ValueError, "exactly once"):
                C.junit_cases(root)
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rows = [
                '<testcase classname="' + classname + '" name="sessionPersists[31]"/>',
                '<testcase classname="' + classname + '" name="sessionPersists[33]"/>',
            ]
            (root / "TEST-robolectric.xml").write_text(
                '<testsuite tests="2" failures="0" errors="0" skipped="0">' +
                "".join(rows) + '</testsuite>', encoding="utf-8"
            )
            with self.assertRaisesRegex(ValueError, "exactly once"):
                C.junit_cases(root)


    def test_full_cross_shard_and_android_ledger_consolidates(self):
        with tempfile.TemporaryDirectory() as d:
            args = self._build_full_fixture(d)
            result = C.consolidate(args)
            self.assertEqual(result["jvm_tests"], 4)
            self.assertEqual(result["release_tests"], 4)
            self.assertEqual(result["android_tests"], 1)
            ledger = json.loads(Path(args.output).read_text(encoding="utf-8"))
            self.assertEqual(ledger["full_suite_safety"]["release_suite"], "PASSED")
            self.assertEqual(ledger["inventory"]["selection_mode"], "dependency-impact")
            self.assertEqual(ledger["inventory"]["deleted_units"][0]["unit_id"], "deleted-unit")
            self.assertEqual(ledger["inventory"]["renamed_units"][0]["renamed_to"], "New.kt")
            states = {x["unit_id"]: x for x in ledger["unit_states"]}
            self.assertEqual(states["i1"]["verification_state"], "TESTED")
            self.assertEqual(states["e1"]["verification_state"], "TESTED")
            self.assertEqual(states["engine-file"]["verification_state"], "TESTED")
            self.assertEqual(states["engine-declaration"]["verification_state"], "UNTESTED")
            self.assertEqual(states["engine-declaration"]["dependency_verification_state"], "TESTED")
            self.assertFalse(states["engine-declaration"]["independently_testable"])
            self.assertEqual(states["engine-declaration"]["verification_basis"], "DECLARATION_INVENTORY_ONLY")
            self.assertTrue(C.valid_integrity(ledger))

    def test_android_manifest_rejects_pr_head_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            args = self._build_full_fixture(d)
            manifest_path = Path(args.android_evidence)
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            manifest["pr_head_sha"] = "wrong-head"
            manifest["integrity_sha256"] = C.digest_json(C.clean_integrity(manifest))
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "PR-head provenance mismatch"):
                C.consolidate(args)

    def test_android_junit_bytes_are_bound_to_the_evidence_manifest(self):
        with tempfile.TemporaryDirectory() as d:
            args = self._build_full_fixture(d)
            report = Path(d) / "android" / "TEST-com.maino.evolve.data.DbInstrumentedTest.xml"
            raw = report.read_text(encoding="utf-8")
            report.write_text(raw.replace('time="0.01"', 'time="0.02"'), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "report hashes"):
                C.consolidate(args)

    def test_jvm_record_with_zero_observed_cases_is_not_verified(self):
        classname = "com.maino.evolve.engine.EngineTest"
        methods = E.class_groups(self.units)[classname]
        manifest = {"shard": "engine", "runtime": self.runtime, "command": self.command}
        record = self._record(classname, methods, self.runtime, self.command, "engine")
        record["method_results"][0]["observed_cases"] = 0
        record["integrity_sha256"] = E.record_integrity(record)
        ok, reason = C.verify_jvm_record(record, manifest, classname, methods, "abc", 10, 1)
        self.assertFalse(ok)
        self.assertEqual(reason, "method-fingerprint-or-outcome-mismatch")

    def test_missing_android_evidence_cannot_pass_required_scope(self):
        with tempfile.TemporaryDirectory() as d:
            args = self._build_full_fixture(d)
            Path(args.android_evidence).unlink()
            with self.assertRaisesRegex(ValueError, "runtime-bound evidence artifact is missing"):
                C.consolidate(args)

    def test_scope_none_preserves_android_units_as_untested(self):
        with tempfile.TemporaryDirectory() as d:
            args = self._build_full_fixture(d)
            Path(args.android_evidence).unlink()
            args.instrumentation_scope = "none"
            args.android_junit_root = str(Path(d) / "no-android-tests")
            result = C.consolidate(args)
            ledger = json.loads(Path(args.output).read_text(encoding="utf-8"))
            state = next(x for x in ledger["unit_states"] if x["unit_id"] == "i1")
            self.assertEqual(state["verification_state"], "UNTESTED")
            self.assertEqual(ledger["android_instrumentation"]["status"], "NOT_REQUIRED")


if __name__ == "__main__":
    unittest.main(verbosity=2)
