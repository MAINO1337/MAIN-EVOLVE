import tempfile,unittest
from pathlib import Path
from analyze_test_durations import build_profile,lpt_partition
class TimingProfileTests(unittest.TestCase):
 def test_junit_deduplicates_debug_release_reports(self):
  with tempfile.TemporaryDirectory() as t:
   root=Path(t);(root/"debug.xml").write_text('<testsuite><testcase classname="com.maino.evolve.engine.A" name="one" time="2.0"/></testsuite>');(root/"release.xml").write_text('<testsuite><testcase classname="com.maino.evolve.engine.A" name="one" time="3.0"/><testcase classname="com.maino.evolve.engine.B" name="two" time="1.0"/></testsuite>')
   p=build_profile(root,target_seconds=2,max_shards=4);self.assertEqual(p["testcase_count"],2);self.assertEqual(p["total_seconds"],4.0);self.assertEqual(p["packages"]["com.maino.evolve.engine"]["recommended_shards"],2)
 def test_lpt_balances_longest_tests_first(self):
  loads=sorted(x["estimated_seconds"] for x in lpt_partition([("A",9),("B",8),("C",7),("D",6)],2));self.assertEqual(loads,[15.0,15.0])
 def test_missing_reports_have_no_timing_data(self):
  with tempfile.TemporaryDirectory() as t:
   p=build_profile(Path(t)/"missing");self.assertEqual(p["status"],"no_timing_data");self.assertEqual(p["class_count"],0)
if __name__=="__main__":unittest.main(verbosity=2)
