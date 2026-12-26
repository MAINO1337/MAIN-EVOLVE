import tempfile
import unittest
from pathlib import Path

from ci_preflight import validate_repository


class PreflightTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "app/src/test/java/com/maino/evolve/engine").mkdir(parents=True)
        (self.root / "app/src/main/aidl/com/maino/evolve").mkdir(parents=True)
        (self.root / "app/src/main/java/com/maino/evolve/compat").mkdir(parents=True)
        (self.root / "app/build.gradle.kts").write_text(
            "android { buildFeatures { compose = true } }", encoding="utf-8"
        )
        (self.root / "app/src/test/java/com/maino/evolve/engine/Test.kt").write_text(
            "package com.maino.evolve.engine", encoding="utf-8"
        )
        workflow = self.root / ".github/workflows/branch-ci.yml"
        workflow.parent.mkdir(parents=True)
        workflow.write_text(
            "matrix:\n        suite:\n"
            "          - { id: automation }\n"
            "          - { id: data }\n"
            "          - { id: engine }\n"
            "          - { id: observer-terminal }\n"
            "          - { id: gradle-check }\n",
            encoding="utf-8",
        )
        runner = self.root / "scripts/ci/run-jvm-test-shard.sh"
        runner.parent.mkdir(parents=True)
        runner.write_text(
            " automation) filters=() ;;\n data) filters=() ;;\n"
            " engine) filters=() ;;\n observer-terminal) filters=() ;;\n"
            " gradle-check) command=() ;;\n",
            encoding="utf-8",
        )

    def tearDown(self):
        self.tmp.cleanup()

    def test_aidl_flag_missing_fails(self):
        (self.root / "app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text(
            "package com.maino.evolve; interface IDeviceControlService {}", encoding="utf-8"
        )
        result = validate_repository(self.root)
        self.assertFalse(result["ok"])
        self.assertTrue(any("buildFeatures.aidl" in error for error in result["errors"]))

    def test_aidl_flag_in_comment_does_not_pass(self):
        (self.root / "app/build.gradle.kts").write_text(
            "android { buildFeatures { compose = true } }\n// aidl = true", encoding="utf-8"
        )
        (self.root / "app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text(
            "package com.maino.evolve; interface IDeviceControlService {}", encoding="utf-8"
        )
        self.assertFalse(validate_repository(self.root)["ok"])

    def test_aidl_enabled_passes(self):
        (self.root / "app/build.gradle.kts").write_text(
            "android { buildFeatures { compose = true; aidl = true } }", encoding="utf-8"
        )
        (self.root / "app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text(
            "package com.maino.evolve; interface IDeviceControlService {}", encoding="utf-8"
        )
        self.assertTrue(validate_repository(self.root)["ok"])

    def test_missing_generated_aidl_import_fails(self):
        (self.root / "app/src/main/java/com/maino/evolve/compat/Client.kt").write_text(
            "package com.maino.evolve.compat\nimport com.maino.evolve.IDeviceControlService",
            encoding="utf-8",
        )
        self.assertTrue(any(
            "IDeviceControlService" in error
            for error in validate_repository(self.root)["errors"]
        ))

    def test_unassigned_test_package_fails(self):
        path = self.root / "app/src/test/java/com/maino/evolve/other/Test.kt"
        path.parent.mkdir(parents=True)
        path.write_text("package com.maino.evolve.other", encoding="utf-8")
        self.assertTrue(any("Unassigned" in error for error in validate_repository(self.root)["errors"]))

    def test_compat_package_fails_until_a_real_shard_is_configured(self):
        path = self.root / "app/src/test/java/com/maino/evolve/compat/CompatTest.kt"
        path.parent.mkdir(parents=True)
        path.write_text("package com.maino.evolve.compat", encoding="utf-8")
        self.assertTrue(any("Unassigned" in error for error in validate_repository(self.root)["errors"]))

    def test_workflow_matrix_and_runner_must_match_preflight_ownership(self):
        workflow = self.root / ".github/workflows/branch-ci.yml"
        workflow.write_text(
            workflow.read_text(encoding="utf-8").replace("id: engine", "id: removed-engine"),
            encoding="utf-8",
        )
        errors = validate_repository(self.root)["errors"]
        self.assertTrue(any("matrix shard IDs" in error for error in errors))

    def test_runner_must_cover_every_declared_shard(self):
        runner = self.root / "scripts/ci/run-jvm-test-shard.sh"
        runner.write_text(
            runner.read_text(encoding="utf-8").replace("engine) filters=() ;;\n", ""),
            encoding="utf-8",
        )
        errors = validate_repository(self.root)["errors"]
        self.assertTrue(any("runner IDs" in error for error in errors))


if __name__ == "__main__":
    unittest.main(verbosity=2)
