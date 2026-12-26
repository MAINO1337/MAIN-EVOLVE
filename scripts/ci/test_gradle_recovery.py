import json,os,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
from run_gradle_with_recovery import main,retry_command_for
class RecoveryTests(unittest.TestCase):
 def test_network_retry(self):self.assertEqual(retry_command_for("dependency_resolution",["gradle","test"]),["gradle","test","--refresh-dependencies"])
 def test_daemon_retry(self):self.assertEqual(retry_command_for("gradle_daemon_crash",["gradle","--max-workers=2","test"]),["gradle","test","--no-daemon","--max-workers=1"])
 def test_deterministic_failures_not_retried(self):
  for c in ("unit_test_failure","kotlin_compile_failure","aidl_generation","out_of_memory","inactivity_timeout","test_timeout","external_cancellation","gradle_failure"):self.assertIsNone(retry_command_for(c,["gradle","test"]))
 @patch("run_gradle_with_recovery.run_attempt")
 def test_transient_failure_retries_once_and_records_recovery(self,run):
  run.side_effect=[{"exit_code":1,"retryable":True,"category":"dependency_resolution"},{"exit_code":0,"retryable":False,"category":"success"}]
  with tempfile.TemporaryDirectory() as t:
   out=Path(t)/"github-output"
   with patch.dict(os.environ,{"GITHUB_OUTPUT":str(out)}),patch("sys.argv",["runner","--shard","engine","--log-dir",t,"--","gradle","testDebugUnitTest"]):self.assertEqual(main(),0)
   self.assertEqual(run.call_count,2);report=json.loads((Path(t)/"gradle-recovery-engine.json").read_text());self.assertTrue(report["retry_succeeded"]);self.assertIn("failure_category=recovered_transient",out.read_text())
 @patch("run_gradle_with_recovery.run_attempt")
 def test_junit_failure_is_not_retried_and_remains_authoritative(self,run):
  run.return_value={"exit_code":1,"retryable":False,"category":"unit_test_failure"}
  with tempfile.TemporaryDirectory() as t:
   out=Path(t)/"github-output"
   with patch.dict(os.environ,{"GITHUB_OUTPUT":str(out)}),patch("sys.argv",["runner","--shard","engine","--log-dir",t,"--","gradle","testDebugUnitTest"]):self.assertEqual(main(),1)
   self.assertEqual(run.call_count,1);report=json.loads((Path(t)/"gradle-recovery-engine.json").read_text());self.assertTrue(report["original_failure_remains_authoritative"]);self.assertIn("failure_category=unit_test_failure",out.read_text())
if __name__=="__main__":unittest.main(verbosity=2)
