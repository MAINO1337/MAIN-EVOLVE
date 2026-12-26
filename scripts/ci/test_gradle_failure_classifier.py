import unittest
from classify_gradle_failure import classify_failure
class ClassifierTests(unittest.TestCase):
 def test_network_retryable(self):
  r=classify_failure("Could not GET repo: Read timed out",1); self.assertEqual(r["category"],"dependency_resolution"); self.assertTrue(r["retryable"])
 def test_aidl_not_retryable(self):
  r=classify_failure("Unresolved reference 'IDeviceControlService'",1); self.assertEqual(r["category"],"aidl_generation"); self.assertFalse(r["retryable"])
if __name__=="__main__": unittest.main(verbosity=2)
