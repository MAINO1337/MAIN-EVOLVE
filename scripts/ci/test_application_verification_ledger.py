import importlib.util, tempfile, unittest
from pathlib import Path
P=Path(__file__).with_name("application_verification_ledger.py")
S=importlib.util.spec_from_file_location("avl",P); A=importlib.util.module_from_spec(S);S.loader.exec_module(A)
class AVLTests(unittest.TestCase):
 def test_inventory_tracks_gradle_wrapper_resources_fixtures_and_aidl(self):
  import subprocess
  with tempfile.TemporaryDirectory() as d:
   root=Path(d)
   files={
    "app/src/main/java/com/maino/evolve/engine/Engine.kt":"package com.maino.evolve.engine\nclass Engine",
    "app/src/main/java/com/maino/evolve/engine/Unused.kt":"package com.maino.evolve.engine\nclass Unused",
    "app/src/test/java/com/maino/evolve/tests/EngineTest.kt":"package com.maino.evolve.tests\nimport org.junit.Test\nimport com.maino.evolve.engine.*\nclass EngineTest { @Test fun runs() { Engine() } }",
    "app/src/test/java/com/maino/evolve/tests/UnusedTest.kt":"package com.maino.evolve.tests\nimport org.junit.Test\nclass UnusedTest { @Test fun irrelevant() {} }",
    "app/src/main/res/values/strings.xml":"<resources><string name=\"app\">EVOLVE</string></resources>",
    "app/src/test/resources/fixture.json":"{}",
    "app/src/main/aidl/com/maino/evolve/engine/IDevice.aidl":"package com.maino.evolve.engine; interface IDevice {}",
    "gradle/wrapper/gradle-wrapper.properties":"distributionUrl=https://services.gradle.org/distributions/gradle-8.9-bin.zip",
    "gradle/wrapper/gradle-wrapper.jar":"wrapper-binary",
    "gradlew":"#!/bin/sh\n",
   }
   for name,value in files.items():
    path=root/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value)
   subprocess.run(["git","init","-q"],cwd=root,check=True)
   subprocess.run(["git","add","."],cwd=root,check=True)
   inv=A.inventory(root)
   test=next(x for x in inv["units"] if x["kind"]=="test-method")
   deps=set(test["dependency_paths"])
   self.assertIn("gradlew",deps)
   self.assertIn("gradle/wrapper/gradle-wrapper.jar",deps)
   self.assertIn("app/src/main/res/values/strings.xml",deps)
   self.assertIn("app/src/test/resources/fixture.json",deps)
   self.assertIn("app/src/main/aidl/com/maino/evolve/engine/IDevice.aidl",deps)
   self.assertIn("app/src/main/java/com/maino/evolve/engine/Engine.kt",deps)
   self.assertNotIn("app/src/main/java/com/maino/evolve/engine/Unused.kt",deps)
   self.assertNotIn("app/src/test/java/com/maino/evolve/tests/UnusedTest.kt",deps)
 def test_multiple_test_classes_in_one_file_require_package_fallback(self):
  import subprocess
  import avl_runtime_evidence as E
  with tempfile.TemporaryDirectory() as d:
   root=Path(d);p=root/"app/src/test/java/com/maino/evolve/engine/MultiTest.kt"
   p.parent.mkdir(parents=True)
   p.write_text("package com.maino.evolve.engine\nclass FirstTest { @Test fun first() {} }\nclass SecondTest { @Test fun second() {} }\n")
   subprocess.run(["git","init","-q"],cwd=root,check=True)
   subprocess.run(["git","add","."],cwd=root,check=True)
   inv=A.inventory(root)
   self.assertEqual(inv["ambiguous_test_files"],["app/src/test/java/com/maino/evolve/engine/MultiTest.kt"])
   plan=E.build_class_plan(inv["units"],"engine",E.runtime_descriptor("engine",{},root),
    E.command_descriptor("engine",root),ambiguous_test_files=inv["ambiguous_test_files"])
   self.assertTrue(plan["requires_package_fallback"])
 def test_multiple_android_test_classes_are_attributed_to_their_declaring_class(self):
  import subprocess
  with tempfile.TemporaryDirectory() as d:
   root=Path(d)
   files={
    "app/src/androidTest/java/x/MultiKotlinTest.kt":"package x\nclass FirstKotlinTest { @Test fun first() {} }\nclass SecondKotlinTest { @Test fun second() {} }\n",
    "app/src/androidTest/java/x/MultiJavaTest.java":"package x;\nclass FirstJavaTest { @Test public void first() {} }\nclass SecondJavaTest { @Test public void second() {} }\n",
   }
   for name,value in files.items():
    path=root/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value)
   subprocess.run(["git","init","-q"],cwd=root,check=True)
   subprocess.run(["git","add","."],cwd=root,check=True)
   inv=A.inventory(root)
   names={x["name"] for x in inv["units"] if x["kind"]=="test-method"}
   self.assertEqual(names,{
    "x.FirstKotlinTest#first","x.SecondKotlinTest#second",
    "x.FirstJavaTest#first","x.SecondJavaTest#second",
   })
 def test_nested_helper_class_does_not_steal_junit_methods(self):
  import subprocess
  with tempfile.TemporaryDirectory() as d:
   root=Path(d)
   path=root/"app/src/test/java/x/ApprovedWorkflowDispatcherTest.kt"
   path.parent.mkdir(parents=True)
   path.write_text("""package x
class ApprovedWorkflowDispatcherTest {
 private class RecordingJournal { val events = mutableListOf<String>() }
 @Test fun firstTest() {}
 @Test fun secondTest() { val example = "{ class FakeInString }" }
}
""")
   subprocess.run(["git","init","-q"],cwd=root,check=True)
   subprocess.run(["git","add","."],cwd=root,check=True)
   inv=A.inventory(root)
   methods=[x["name"] for x in inv["units"] if x["kind"]=="test-method"]
   self.assertEqual(methods,[
    "x.ApprovedWorkflowDispatcherTest#firstTest",
    "x.ApprovedWorkflowDispatcherTest#secondTest",
   ])
   self.assertEqual(inv["ambiguous_test_files"],[])
 def test_java_method_declarations_are_stably_labelled(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"Foo.java"
   src="package x;\npublic class Foo {\n public void run(int count) {}\n private static String read(String path) { return path; }\n}"
   rows=A.declarations(p,src,"app/src/main/java/x/Foo.java")
   methods=[x for x in rows if x["kind"]=="java-method"]
   self.assertEqual(len(methods),2)
   self.assertTrue(any(x["name"]=="x.Foo.run(int count)" for x in methods))
 def test_java_junit_method_is_inventoried(self):
  self.assertEqual(A.JAVA_TEST.findall("@Test public void works() {}"),["works"])
 def test_kotlin_backtick_junit_method_is_inventoried(self):
  match=next(A.TEST.finditer("@Test fun `does work`() {}"))
  self.assertEqual(match.group(2),"does work")
 def test_initial_inventory_is_untested_not_invalidated(self):
  current={"files":[{"path":"A.kt","fingerprint":"a"}],
   "units":[{"id":"file:A","path":"A.kt","kind":"file","fingerprint":"a","category":"application"},
    {"id":"t","path":"Test.kt","kind":"test-method","name":"x.Test#works","fingerprint":"f"}],
   "edges":[],"uncertain_files":[]}
  result=A.plan(current,None,"")
  self.assertEqual(current["units"][0]["verification_state"],"UNTESTED")
  self.assertEqual(result["selected_tests"][0]["verification_state"],"UNTESTED")
 def test_existing_baseline_change_is_invalidated(self):
  current={"files":[{"path":"A.kt","fingerprint":"new"}],
   "units":[{"id":"file:A","path":"A.kt","kind":"file","fingerprint":"new","category":"application"},
    {"id":"t","path":"Test.kt","kind":"test-method","name":"x.Test#works","fingerprint":"f"}],
   "edges":[{"from":"Test.kt","to":"A.kt"}],"uncertain_files":[]}
  baseline={"files":[{"path":"A.kt","fingerprint":"old"}],"edges":[{"from":"Test.kt","to":"A.kt"}],"evidence":[]}
  result=A.plan(current,baseline,"")
  self.assertEqual(current["units"][0]["verification_state"],"INVALIDATED")
  self.assertEqual(result["selected_tests"][0]["verification_state"],"INVALIDATED")
 def test_stable_id(self): self.assertEqual(A.stable("x.kt","class","A"),A.stable("x.kt","class","A"))
 def test_overloaded_function_identity_survives_new_sibling_overload(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"Thing.kt"
   before=A.declarations(p,"package x\nfun run(value: Int) {}","app/src/main/Thing.kt")
   after=A.declarations(p,"package x\nfun extra() {}\nfun run(value: Int) {}","app/src/main/Thing.kt")
   first=next(x["id"] for x in before if x["kind"]=="fun")
   second=next(x["id"] for x in after if x["name"].endswith("run:(value: Int)"))
   self.assertEqual(first,second)
 def test_dependency_change_cannot_reuse_test_fingerprint(self):
  graph={"Test.kt":{"Service.kt"},"Service.kt":{"Contract.kt"},"Contract.kt":set()}
  before={"Test.kt":"t","Service.kt":"s","Contract.kt":"v1"}
  after={"Test.kt":"t","Service.kt":"s","Contract.kt":"v2"}
  old,_=A.closure_fingerprint("Test.kt",graph,before)
  new,_=A.closure_fingerprint("Test.kt",graph,after)
  self.assertNotEqual(old,new)
 def test_unrelated_source_change_preserves_fingerprint(self):
  graph={"Test.kt":{"Service.kt"},"Service.kt":set(),"Other.kt":set()}
  before={"Test.kt":"t","Service.kt":"s","Other.kt":"o1"}
  after={"Test.kt":"t","Service.kt":"s","Other.kt":"o2"}
  old,_=A.closure_fingerprint("Test.kt",graph,before)
  new,_=A.closure_fingerprint("Test.kt",graph,after)
  self.assertEqual(old,new)
 def test_direct_and_transitive_invalidation(self):
  old={"files":[{"path":p,"fingerprint":"a"} for p in ("contract","service","ui")],"edges":[{"from":"service","to":"contract"},{"from":"ui","to":"service"}]}
  new={"files":[{"path":"contract","fingerprint":"b"},{"path":"service","fingerprint":"a"},{"path":"ui","fingerprint":"a"}],"edges":old["edges"]}
  c,a=A.impact(old,new);self.assertEqual(c,{"contract"});self.assertEqual(a,{"contract","service","ui"})
 def test_baseline_plan_reports_deleted_and_renamed_units(self):
  current={"files":[{"path":"New.kt","fingerprint":"same"}],
   "units":[{"id":"new","path":"New.kt","kind":"file","fingerprint":"same","category":"application"}],
   "edges":[],"uncertain_files":[]}
  baseline={"files":[{"path":"Old.kt","fingerprint":"same"},{"path":"Gone.kt","fingerprint":"gone"}],"edges":[]}
  result=A.plan(current,baseline,"")
  self.assertEqual(result["deleted_paths"],["Gone.kt"])
  self.assertEqual(result["renamed_paths"][0]["from"],"Old.kt")
  self.assertEqual(result["renamed_paths"][0]["to"],"New.kt")
  self.assertEqual(result["deleted_units"][0]["verification_state"],"INVALIDATED")
  self.assertEqual(result["renamed_units"][0]["verification_state"],"INVALIDATED")
 def test_rename_and_delete(self):
  c,a=A.impact({"files":[{"path":"old","fingerprint":"x"}],"edges":[]},{"files":[{"path":"new","fingerprint":"x"}],"edges":[]})
  self.assertEqual(c,{"old","new"});self.assertEqual(a,c)
 def test_build_config_dependency(self):
  old={"files":[{"path":"gradle","fingerprint":"a"},{"path":"src","fingerprint":"a"}],"edges":[{"from":"src","to":"gradle"}]}
  new={"files":[{"path":"gradle","fingerprint":"b"},{"path":"src","fingerprint":"a"}],"edges":old["edges"]}
  self.assertIn("src",A.impact(old,new)[1])
 def test_missing_and_corrupt_evidence_fail_closed(self):
  r=A.sign({"test_id":"t","fingerprint":"f","outcome":"success"},"secret")
  self.assertTrue(A.valid(r,"secret"));self.assertFalse(A.valid(r,""));r["fingerprint"]="tampered";self.assertFalse(A.valid(r,"secret"))
 def test_failed_skipped_cancelled_not_green(self):
  for status in ("failure","skipped","cancelled","incomplete"):
   r=A.sign({"test_id":"t","fingerprint":"f","outcome":status},"key")
   self.assertNotEqual(r["outcome"],"success")
 def test_declarations_are_not_independent_tests(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"A.kt";p.write_text("package x\nclass A { fun run() {} }")
   rows=A.declarations(p,p.read_text(),"A.kt");self.assertTrue(rows);self.assertTrue(all(not x["independently_testable"] for x in rows))
if __name__=="__main__":unittest.main()
