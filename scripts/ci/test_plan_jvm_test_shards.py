import tempfile
import unittest
from pathlib import Path

from plan_jvm_test_shards import plan_shards


class PlanJvmTestShardsTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.test_root = self.root / "app/src/test/java/com/maino/evolve/engine"
        self.test_root.mkdir(parents=True)

    def tearDown(self):
        self.temp.cleanup()

    def add_test(self, name, size=20):
        path = self.test_root / f"{name}.kt"
        path.write_text("package com.maino.evolve.engine\n" + ("// x\n" * size), encoding="utf-8")

    def test_every_class_is_assigned_once_and_within_limit(self):
        for index in range(11):
            self.add_test(f"Test{index}", index + 1)
        suites = plan_shards(self.root, max_classes=3)
        class_suites = [suite for suite in suites if suite["id"].startswith("class-")]
        assigned = [name for suite in class_suites for name in suite["classes"]]
        self.assertEqual(len(assigned), 11)
        self.assertEqual(len(set(assigned)), 11)
        self.assertTrue(all(1 <= len(suite["classes"]) <= 3 for suite in class_suites))
        self.assertEqual(suites[-1]["id"], "gradle-check")

    def test_missing_package_fails_closed(self):
        (self.test_root / "BrokenTest.kt").write_text("class BrokenTest", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "no package declaration"):
            plan_shards(self.root)

    def test_empty_test_tree_fails_closed(self):
        for path in self.test_root.glob("*.kt"):
            path.unlink()
        with self.assertRaisesRegex(ValueError, "No JVM test sources"):
            plan_shards(self.root)

    def test_invalid_class_limit_fails(self):
        self.add_test("OnlyTest")
        with self.assertRaisesRegex(ValueError, "at least 1"):
            plan_shards(self.root, max_classes=0)

    def test_historical_durations_drive_balanced_deterministic_shards(self):
        import json
        for index in range(8): self.add_test(f"Timed{index}", 10)
        history = self.root / "timings.json"
        history.write_text(json.dumps({"schema_version": 1, "classes": {
            "com.maino.evolve.engine.Timed0": 9.0, "com.maino.evolve.engine.Timed1": 8.0,
            "com.maino.evolve.engine.Timed2": 7.0, "com.maino.evolve.engine.Timed3": 6.0,
            "com.maino.evolve.engine.Timed4": 5.0, "com.maino.evolve.engine.Timed5": 4.0,
            "com.maino.evolve.engine.Timed6": 3.0, "com.maino.evolve.engine.Timed7": 2.0
        }}), encoding="utf-8")
        first = plan_shards(self.root, max_classes=2, timings=history)
        self.assertEqual(first, plan_shards(self.root, max_classes=2, timings=history))
        loads = sorted(s["estimated_seconds"] for s in first if s["id"].startswith("class-"))
        self.assertEqual(loads, [11.0, 11.0, 11.0, 11.0])

    def test_historical_balancing_packs_across_package_boundaries(self):
        import json
        packages = ("com.maino.evolve.automation", "com.maino.evolve.engine")
        weighted_classes = (
            (packages[0], "AutoSlow", 9.0), (packages[1], "EngineSlow", 8.0),
            (packages[0], "AutoMedium", 7.0), (packages[1], "EngineMedium", 6.0),
            (packages[0], "AutoFast", 5.0), (packages[1], "EngineFast", 4.0),
            (packages[0], "AutoTiny", 3.0), (packages[1], "EngineTiny", 2.0),
        )
        history = {}
        for package, name, duration in weighted_classes:
            directory = self.root / "app/src/test/java" / Path(*package.split("."))
            directory.mkdir(parents=True, exist_ok=True)
            (directory / f"{name}.kt").write_text(
                f"package {package}\n" + ("// x\n" * 10), encoding="utf-8"
            )
            history[f"{package}.{name}"] = duration
        timing_file = self.root / "mixed-package-timings.json"
        timing_file.write_text(json.dumps({"schema_version": 1, "classes": history}), encoding="utf-8")

        suites = plan_shards(self.root, max_classes=2, timings=timing_file)
        class_suites = [suite for suite in suites if suite["id"].startswith("class-")]
        loads = sorted(suite["estimated_seconds"] for suite in class_suites)
        self.assertEqual(loads, [11.0, 11.0, 11.0, 11.0])
        self.assertTrue(all(
            {name.rsplit(".", 1)[0] for name in suite["classes"]} == set(packages)
            for suite in class_suites
        ))

    def test_missing_and_malformed_history_fall_back_to_source_sizes(self):
        self.add_test("FallbackA", 1); self.add_test("FallbackB", 4)
        missing = plan_shards(self.root, max_classes=1, timings=self.root / "missing.json")
        malformed = self.root / "bad.json"; malformed.write_text("{not-json", encoding="utf-8")
        self.assertEqual(missing, plan_shards(self.root, max_classes=1, timings=malformed))
        self.assertTrue(all(s["estimated_seconds"] is None for s in missing if s["id"].startswith("class-")))

    def test_unseen_classes_get_source_size_scaled_duration_estimates(self):
        import json
        self.add_test("Known", 10); self.add_test("NewSmall", 5); self.add_test("NewLarge", 20)
        history = self.root / "timings.json"
        history.write_text(json.dumps({"schema_version": 1, "classes": {"com.maino.evolve.engine.Known": 2.0}}), encoding="utf-8")
        suites = plan_shards(self.root, max_classes=1, timings=history)
        loads = {n: s["estimated_seconds"] for s in suites if s["id"].startswith("class-") for n in s["classes"]}
        self.assertEqual(loads["com.maino.evolve.engine.Known"], 2.0)
        self.assertLess(loads["com.maino.evolve.engine.NewSmall"], loads["com.maino.evolve.engine.NewLarge"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
