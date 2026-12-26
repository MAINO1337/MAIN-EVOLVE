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
        path.write_text("package com.maino.evolve.engine\\n" + ("// x\\n" * size), encoding="utf-8")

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


if __name__ == "__main__":
    unittest.main(verbosity=2)
