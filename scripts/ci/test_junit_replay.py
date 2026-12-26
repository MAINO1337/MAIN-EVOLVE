import tempfile,unittest
from pathlib import Path
from replay_failed_junit import failed_selectors
class ReplayTests(unittest.TestCase):
 def test_failed_cases_only(self):
  with tempfile.TemporaryDirectory() as t:
   (Path(t)/"TEST.xml").write_text('<testsuite><testcase classname="A" name="bad"><failure/></testcase><testcase classname="A" name="ok"/><testcase classname="B" name="parameter[0]"><error/></testcase></testsuite>')
   self.assertEqual([x["selector"] for x in failed_selectors(Path(t))],["A.bad","B"])
 def test_bad_xml_ignored(self):
  with tempfile.TemporaryDirectory() as t:
   (Path(t)/"bad.xml").write_text("<testsuite");self.assertEqual(failed_selectors(Path(t)),[])
if __name__=="__main__":unittest.main(verbosity=2)
