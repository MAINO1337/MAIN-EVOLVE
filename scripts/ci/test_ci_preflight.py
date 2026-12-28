import tempfile,unittest
from pathlib import Path
from ci_preflight import validate_repository
class PreflightTests(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.root=Path(self.tmp.name);(self.root/"app/src/test/java/com/maino/evolve/engine").mkdir(parents=True);(self.root/"app/src/main/aidl/com/maino/evolve").mkdir(parents=True);(self.root/"app/src/main/java/com/maino/evolve/compat").mkdir(parents=True);(self.root/"app/build.gradle.kts").write_text("android { buildFeatures { compose = true } }");(self.root/"app/src/test/java/com/maino/evolve/engine/Test.kt").write_text("package com.maino.evolve.engine")
 def tearDown(self):self.tmp.cleanup()
 def test_aidl_flag_missing_fails(self):
  (self.root/"app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text("package com.maino.evolve; interface IDeviceControlService {}");r=validate_repository(self.root);self.assertFalse(r["ok"]);self.assertTrue(any("buildFeatures.aidl" in x for x in r["errors"]))
 def test_aidl_flag_in_comment_does_not_pass(self):
  (self.root/"app/build.gradle.kts").write_text("android { buildFeatures { compose = true } }\n// aidl = true");(self.root/"app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text("package com.maino.evolve; interface IDeviceControlService {}");self.assertFalse(validate_repository(self.root)["ok"])
 def test_aidl_enabled_passes(self):
  (self.root/"app/build.gradle.kts").write_text("android { buildFeatures { compose = true; aidl = true } }");(self.root/"app/src/main/aidl/com/maino/evolve/IDeviceControlService.aidl").write_text("package com.maino.evolve; interface IDeviceControlService {}");self.assertTrue(validate_repository(self.root)["ok"])
 def test_missing_generated_aidl_import_fails(self):
  (self.root/"app/src/main/java/com/maino/evolve/compat/Client.kt").write_text("package com.maino.evolve.compat\nimport com.maino.evolve.IDeviceControlService");self.assertTrue(any("IDeviceControlService" in x for x in validate_repository(self.root)["errors"]))
 def test_unassigned_test_package_fails(self):
  p=self.root/"app/src/test/java/com/maino/evolve/other/Test.kt";p.parent.mkdir(parents=True);p.write_text("package com.maino.evolve.other");self.assertTrue(any("Unassigned" in x for x in validate_repository(self.root)["errors"]))
 def test_compat_package_is_assigned_to_compat_shard(self):
  p=self.root/"app/src/test/java/com/maino/evolve/compat/CancellableResultTest.kt";p.parent.mkdir(parents=True,exist_ok=True);p.write_text("package com.maino.evolve.compat")
  r=validate_repository(self.root);self.assertTrue(r["ok"],r["errors"]);self.assertEqual(r["shard_source_counts"]["compat"],1)
if __name__=="__main__":unittest.main(verbosity=2)
