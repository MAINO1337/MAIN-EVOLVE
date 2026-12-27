import importlib.util
import tempfile
import unittest
from pathlib import Path

MODULE = Path(__file__).with_name("test_unit_fingerprint.py")
SPEC = importlib.util.spec_from_file_location("unit_fingerprint", MODULE)
MOD = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MOD)

class UnitFingerprintTests(unittest.TestCase):
    def test_fingerprint_inventory_is_unique_and_sha256(self):
        units = MOD.units()
        self.assertTrue(units)
        self.assertTrue(all(len(item["fingerprint"]) == 64 for item in units))
        ids = [item["id"] for item in units]
        self.assertEqual(len(ids), len(set(ids)))

    def test_import_graph_includes_package_local_dependencies(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            prod = root / "main" / "com" / "example"
            test = root / "test" / "com" / "example"
            prod.mkdir(parents=True); test.mkdir(parents=True)
            (prod / "Engine.kt").write_text("package com.example\\nimport com.example.util.Helper\\nclass Engine")
            helper_dir = root / "main" / "com" / "example" / "util"
            helper_dir.mkdir()
            (helper_dir / "Helper.kt").write_text("package com.example.util\\nclass Helper")
            test_file = test / "EngineTest.kt"
            test_file.write_text("package com.example\\nimport org.junit.Test\\nimport com.example.Engine\\nclass EngineTest")
            original = MOD.PROD_ROOTS
            try:
                MOD.PROD_ROOTS = (root / "main",)
                deps = MOD.dependencies(test_file, [prod / "Engine.kt", helper_dir / "Helper.kt"])
                self.assertIn(prod / "Engine.kt", deps)
                self.assertIn(helper_dir / "Helper.kt", deps)
            finally:
                MOD.PROD_ROOTS = original

if __name__ == "__main__":
    unittest.main(verbosity=2)
