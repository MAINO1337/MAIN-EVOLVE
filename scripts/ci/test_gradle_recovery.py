import unittest
from run_gradle_with_recovery import retry_command_for
class RecoveryTests(unittest.TestCase):
 def test_network_retry(self):
  self.assertEqual(retry_command_for("dependency_resolution",["gradle","test"]),["gradle","test","--refresh-dependencies"])
 def test_daemon_retry(self):
  self.assertEqual(retry_command_for("gradle_daemon_crash",["gradle","--max-workers=2","test"]),["gradle","test","--no-daemon","--max-workers=1"])
 def test_deterministic_failures_not_retried(self):
  for c in ("unit_test_failure","kotlin_compile_failure","aidl_generation","out_of_memory","inactivity_timeout","test_timeout","external_cancellation","gradle_failure"):
   self.assertIsNone(retry_command_for(c,["gradle","test"]))
if __name__=="__main__":unittest.main(verbosity=2)
