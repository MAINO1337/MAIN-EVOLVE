import unittest
from classify_gradle_failure import classify_failure
class ClassifierTests(unittest.TestCase):
 def test_network_failure_is_retryable(self):
  r=classify_failure("Could not GET repo: Read timed out",1);self.assertEqual(r["category"],"dependency_resolution");self.assertTrue(r["retryable"])
 def test_missing_artifact_is_not_retryable(self):
  r=classify_failure("Could not resolve all files for configuration ':app:debugCompileClasspath'",1);self.assertEqual(r["category"],"dependency_configuration_failure");self.assertFalse(r["retryable"])
 def test_daemon_crash_is_retryable(self):self.assertTrue(classify_failure("Gradle build daemon disappeared unexpectedly",1)["retryable"])
 def test_oom_is_not_retryable(self):
  r=classify_failure("OutOfMemoryError: Java heap space\nGradle build daemon disappeared unexpectedly",1);self.assertEqual(r["category"],"out_of_memory");self.assertFalse(r["retryable"])
 def test_aidl_failure_is_not_retryable(self):
  r=classify_failure("Unresolved reference 'IDeviceControlService'",1);self.assertEqual(r["category"],"aidl_generation");self.assertFalse(r["retryable"])
 def test_junit_failure_is_not_retryable(self):
  r=classify_failure("Test > bad FAILED\nThere were failing tests",1);self.assertEqual(r["category"],"unit_test_failure");self.assertFalse(r["retryable"])
 def test_cancellation_is_not_retryable(self):
  r=classify_failure("WATCHDOG_EXTERNAL_CANCELLATION",143);self.assertEqual(r["category"],"external_cancellation");self.assertFalse(r["retryable"])
if __name__=="__main__":unittest.main(verbosity=2)
