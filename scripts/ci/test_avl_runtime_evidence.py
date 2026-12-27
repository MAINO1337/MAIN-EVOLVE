import importlib.util
import tempfile
import unittest
from pathlib import Path

P=Path(__file__).with_name("avl_runtime_evidence.py")
S=importlib.util.spec_from_file_location("avl_runtime_evidence",P)
A=importlib.util.module_from_spec(S);S.loader.exec_module(A)

def successful_method_results(methods,runtime,command):
 runtime_hash=A.sha256_json(runtime);command_hash=A.sha256_json(command)
 return [{"test_id":x["test_id"],"method":x["method"],
  "fingerprint":A.sha256_json({"test_id":x["test_id"],"source_fingerprint":x["source_fingerprint"],
   "runtime_sha256":runtime_hash,"command_sha256":command_hash}),
  "outcome":"success","observed_cases":1,"failures":0,"errors":0,"skipped":0} for x in methods]

class RuntimeEvidenceTests(unittest.TestCase):
 def setUp(self):
  self.env={"RUNNER_OS":"Linux","RUNNER_ARCH":"X64","ImageOS":"ubuntu24","ImageVersion":"20261201.1","JAVA_VERSION":"17.0.13","GRADLE_VERSION":"8.9"}
  self.runtime=A.runtime_descriptor("engine",self.env,root=Path(__file__).parent)
  self.command=A.command_descriptor("engine")
  self.units=[
   {"kind":"test-method","id":"id1","name":"com.maino.evolve.engine.EngineTest#works","fingerprint":"source1","path":"EngineTest.kt"},
   {"kind":"test-method","id":"id2","name":"com.maino.evolve.engine.EngineTest#rejects","fingerprint":"source2","path":"EngineTest.kt"},
  ]
  self.trusted={"app_slug":"github-actions","check_conclusion":"success","check_title":"AVL evidence manifest v1",
   "workflow_event":"push","workflow_branch":"main","workflow_conclusion":"success",
   "workflow_head_sha":"abc123","workflow_id_matches":True,"manifest_integrity_valid":True}
 def test_gradle_runtime_parser_skips_banner_separators(self):
  self.assertEqual(A.parse_gradle_version("------------------------------------------------------------\nGradle 8.9\nBuild time: ..."),"8.9")
 def test_runtime_changes_invalidate_fingerprint(self):
  a=A.runtime_descriptor("engine",self.env,root=Path(__file__).parent)
  changed={**self.env,"JAVA_VERSION":"21.0.1"}
  b=A.runtime_descriptor("engine",changed,root=Path(__file__).parent)
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  self.assertNotEqual(A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,a,self.command),
                      A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,b,self.command))
 def test_command_changes_invalidate_fingerprint(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  other={**self.command,"task":":app:testReleaseUnitTest"}
  self.assertNotEqual(A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command),
                      A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,other))
 def test_class_is_atomic_and_uses_exact_class_selector(self):
  methods=A.class_groups(self.units)
  self.assertEqual(len(methods),1)
  self.assertEqual(A.gradle_test_filters({"selected_classes":[{"selector":"com.maino.evolve.engine.EngineTest"}]}),
                   ["com.maino.evolve.engine.EngineTest"])
 def test_missing_or_untrusted_provenance_never_reuses(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":fp,"test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),"method_results":successful_method_results(methods,self.runtime,self.command),"outcome":"success",
   "runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  self.assertTrue(A.verify_trusted_record(record,self.trusted,self.runtime,self.command))
  for key in ("app_slug","workflow_event","workflow_branch","workflow_conclusion","manifest_integrity_valid"):
   bad={**self.trusted,key:"untrusted"}
   self.assertFalse(A.verify_trusted_record(record,bad,self.runtime,self.command))
 def test_missing_per_method_evidence_never_reuses_class(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":fp,
   "test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),
   "method_results":successful_method_results(methods,self.runtime,self.command)[:-1],"outcome":"success",
   "runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  self.assertFalse(A.verify_trusted_record(record,self.trusted,self.runtime,self.command))
 def test_corrupt_per_test_fingerprint_never_reuses_class(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":fp,
   "test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),
   "method_results":successful_method_results(methods,self.runtime,self.command),"outcome":"success",
   "runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["method_results"][0]["fingerprint"]="tampered"
  record["integrity_sha256"]=A.record_integrity(record)
  self.assertFalse(A.verify_class_record(record,self.trusted,self.runtime,self.command,methods))
 def test_failed_skipped_or_incomplete_records_never_reuse(self):
  for outcome in ("failure","skipped","incomplete"):
   record={"outcome":outcome,"failures":1 if outcome=="failure" else 0,
    "errors":0,"skipped":1 if outcome=="skipped" else 0}
   record["integrity_sha256"]=A.record_integrity(record)
   self.assertFalse(A.verify_trusted_record(record,self.trusted,self.runtime,self.command))
 def test_command_fingerprint_includes_runner_and_workflow_files(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d);(root/"scripts/ci").mkdir(parents=True);(root/".github/workflows").mkdir(parents=True)
   for path in ("scripts/ci/run-jvm-test-shard.sh","scripts/ci/run_gradle_with_recovery.py",
                "scripts/ci/validate-jvm-test-shards.sh",".github/workflows/branch-ci.yml"):
    (root/path).write_text("v1")
   first=A.command_descriptor("engine",root)
   (root/"scripts/ci/run-jvm-test-shard.sh").write_text("v2")
   second=A.command_descriptor("engine",root)
   self.assertNotEqual(A.sha256_json(first),A.sha256_json(second))
 def test_unobserved_exact_class_evidence_is_carried_forward(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),"method_results":successful_method_results(methods,self.runtime,self.command),
   "fingerprint":fp,"runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "outcome":"success","expected_methods":2,"observed_cases":2,"failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  with tempfile.TemporaryDirectory() as d:
   (Path(d)/"TEST-empty.xml").write_text('<testsuite tests="0" failures="0" errors="0" skipped="0"/>')
   manifest=A.build_evidence(self.units,d,"engine",self.runtime,self.command,"def456",124,1,
    {"records":[{"record":record,"trusted_check":self.trusted}]})
   self.assertEqual(len(manifest["records"]),1)
   carried=manifest["records"][0]
   self.assertEqual(carried["source_sha"],"def456")
   self.assertEqual(carried["execution_state"],"CACHED")
   self.assertEqual(carried["evidence_origin"]["source_sha"],"abc123")
   self.assertEqual(carried["workflow_run_id"],124)
   self.assertEqual(carried["integrity_sha256"],A.record_integrity(carried))
   states={x["unit_id"]:x for x in manifest["unit_states"]}
   self.assertEqual(states["id1"]["verification_state"],"TESTED")
   self.assertEqual(states["id1"]["execution_state"],"CACHED")
 def test_stale_runtime_marks_prior_verified_class_invalidated(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  old=A.runtime_descriptor("engine",self.env,root=Path(__file__).parent)
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,old,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":fp,"test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),"method_results":successful_method_results(methods,self.runtime,self.command),"outcome":"success",
   "runtime_sha256":A.sha256_json(old),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  new_runtime={**old,"java":"21"}
  plan=A.build_class_plan(self.units,"engine",new_runtime,self.command,
   {"records":[{"record":record,"trusted_check":self.trusted}]})
  self.assertEqual(plan["selected_classes"][0]["verification_state"],"INVALIDATED")
 def test_junit_evidence_requires_every_expected_method_and_no_skips(self):
  units=[
   {"kind":"test-method","id":"t1","name":"com.maino.evolve.engine.EngineTest#works","fingerprint":"f1","path":"EngineTest.kt"},
   {"kind":"test-method","id":"t2","name":"com.maino.evolve.engine.EngineTest#rejects","fingerprint":"f2","path":"EngineTest.kt"},
   {"kind":"test-method","id":"android","name":"com.maino.evolve.engine.EngineTest#instrumented","fingerprint":"f3","path":"app/src/androidTest/java/EngineTest.kt"},
   {"kind":"file","id":"file1","path":"EngineTest.kt"},
  ]
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"TEST-EngineTest.xml"
   p.write_text('<testsuite tests="2" failures="0" errors="0" skipped="0"><testcase classname="com.maino.evolve.engine.EngineTest" name="works"/><testcase classname="com.maino.evolve.engine.EngineTest" name="rejects"/></testsuite>')
   manifest=A.build_evidence(units,d,"engine",self.runtime,self.command,"abc123",123,1)
   self.assertEqual(len(manifest["records"]),1)
   self.assertEqual(manifest["records"][0]["outcome"],"success")
   self.assertEqual(len(manifest["records"][0]["method_results"]),2)
   self.assertTrue(all(x["outcome"]=="success" for x in manifest["records"][0]["method_results"]))
   self.assertNotIn("android",manifest["records"][0]["test_ids"])
   unit_states={x["unit_id"]:x for x in manifest["unit_states"]}
   self.assertEqual(unit_states["t1"]["verification_state"],"TESTED")
   self.assertEqual(unit_states["t1"]["execution_state"],"EXECUTED")
   self.assertEqual(unit_states["file1"]["verification_state"],"TESTED")
   self.assertEqual(unit_states["android"]["verification_state"],"UNTESTED")
 def test_junit_missing_method_or_skipped_test_is_not_evidence(self):
  units=[
   {"kind":"test-method","id":"t1","name":"com.maino.evolve.engine.EngineTest#works","fingerprint":"f1","path":"EngineTest.kt"},
   {"kind":"test-method","id":"t2","name":"com.maino.evolve.engine.EngineTest#rejects","fingerprint":"f2","path":"EngineTest.kt"},
  ]
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"TEST-EngineTest.xml"
   p.write_text('<testsuite tests="2" failures="0" errors="0" skipped="1"><testcase classname="com.maino.evolve.engine.EngineTest" name="works"/><testcase classname="com.maino.evolve.engine.EngineTest" name="rejects"><skipped/></testcase></testsuite>')
   record=A.build_evidence(units,d,"engine",self.runtime,self.command,"abc123",123,1)["records"][0]
   self.assertEqual(record["outcome"],"incomplete")
   self.assertEqual({x["method"]:x["outcome"] for x in record["method_results"]}["rejects"],"incomplete")
   unit_states={x["unit_id"]:x for x in A.build_evidence(units,d,"engine",self.runtime,self.command,"abc123",123,1)["unit_states"]}
   self.assertEqual(unit_states["t2"]["verification_state"],"INVALIDATED")
 def test_manifest_corruption_is_rejected_on_restore(self):
  manifest={"schema":1,"records":[]}
  manifest["integrity_sha256"]=A.sha256_json(manifest)
  self.assertEqual(len(A.restore_baseline([{"manifest":manifest,"trusted_check":self.trusted}])["records"]),0)
  manifest["records"].append({"record":{"outcome":"success"}})
  self.assertEqual(len(A.restore_baseline([{"manifest":manifest,"trusted_check":self.trusted}])["records"]),0)
 def test_verified_success_restores_as_cached(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  fp=A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command)
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":fp,"test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),"method_results":successful_method_results(methods,self.runtime,self.command),"outcome":"success",
   "runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  all_units=self.units+[{"id":"file1","path":"EngineTest.kt","kind":"file"}]
  plan=A.build_class_plan(all_units,"engine",self.runtime,self.command,
   {"records":[{"record":record,"trusted_check":self.trusted}]})
  self.assertEqual(len(plan["cached_classes"]),1)
  self.assertEqual(plan["cached_classes"][0]["verification_state"],"TESTED")
  self.assertEqual(plan["cached_classes"][0]["execution_state"],"CACHED")
  states={x["unit_id"]:x for x in plan["unit_states"]}
  self.assertEqual(states["id1"]["verification_state"],"TESTED")
  self.assertEqual(states["id1"]["execution_state"],"CACHED")
  self.assertEqual(states["file1"]["verification_state"],"TESTED")
  self.assertEqual(states["file1"]["execution_state"],"CACHED")
 def test_unrelated_test_units_are_scoped_to_their_own_shard(self):
  unit={"id":"data-test","kind":"test-method","name":"com.maino.evolve.data.DatabaseTest#loads",
        "path":"app/src/test/java/com/maino/evolve/data/DatabaseTest.kt","fingerprint":"data-fingerprint"}
  plan=A.build_class_plan([unit],"engine",self.runtime,self.command)
  state=plan["unit_states"][0]
  self.assertEqual(state["verification_state"],"UNTESTED")
  self.assertEqual(state["execution_state"],"NOT_EXECUTED")
  self.assertEqual(state["coverage_scope"],"data")
 def test_missing_evidence_is_untested_and_changed_unit_invalidated(self):
  all_units=self.units+[{"id":"file1","path":"EngineTest.kt","kind":"file"}]
  plan=A.build_class_plan(all_units,"engine",self.runtime,self.command)
  self.assertEqual(plan["selected_classes"][0]["verification_state"],"UNTESTED")
  self.assertTrue(all(x["verification_state"]=="UNTESTED" for x in plan["unit_states"]))
  states={x["unit_id"]:x for x in plan["unit_states"]}
  self.assertEqual(states["file1"]["verification_state"],"UNTESTED")
  changed=A.build_class_plan(all_units,"engine",self.runtime,self.command,changed_paths=["EngineTest.kt"])
  self.assertEqual(changed["selected_classes"][0]["verification_state"],"INVALIDATED")
  self.assertTrue(all(x["verification_state"]=="INVALIDATED" for x in changed["unit_states"]))
  changed_states={x["unit_id"]:x for x in changed["unit_states"]}
  self.assertEqual(changed_states["file1"]["verification_state"],"INVALIDATED")
 def test_uncertain_dependency_invalidates_only_dependent_class(self):
  units=self.units+[{"kind":"test-method","id":"id3","name":"com.maino.evolve.engine.OtherTest#works",
    "fingerprint":"other","path":"OtherTest.kt","dependency_paths":["OtherTest.kt","Unresolved.kt"]}]
  plan=A.build_class_plan(units,"engine",self.runtime,self.command,uncertain_paths=["Unresolved.kt"])
  states={x["class"]:x["verification_state"] for x in plan["selected_classes"]}
  self.assertEqual(states["com.maino.evolve.engine.OtherTest"],"INVALIDATED")
  self.assertEqual(states["com.maino.evolve.engine.EngineTest"],"UNTESTED")
 def test_unrelated_runtime_or_command_never_matches_evidence(self):
  methods=A.class_groups(self.units)["com.maino.evolve.engine.EngineTest"]
  record={"class":"com.maino.evolve.engine.EngineTest","fingerprint":A.class_fingerprint("com.maino.evolve.engine.EngineTest",methods,self.runtime,self.command),
   "test_ids":[x["test_id"] for x in methods],"expected_methods":len(methods),"method_results":successful_method_results(methods,self.runtime,self.command),"outcome":"success","runtime_sha256":A.sha256_json(self.runtime),"command_sha256":A.sha256_json(self.command),
   "failures":0,"errors":0,"skipped":0,"source_sha":"abc123"}
  record["integrity_sha256"]=A.record_integrity(record)
  plan=A.build_class_plan(self.units,"engine",self.runtime,{**self.command,"task":":app:testReleaseUnitTest"},
   {"records":[{"record":record,"trusted_check":self.trusted}]})
  self.assertEqual(len(plan["selected_classes"]),1)
  self.assertEqual(plan["selected_classes"][0]["verification_state"],"INVALIDATED")
  self.assertEqual(len(plan["cached_classes"]),0)
if __name__=="__main__":unittest.main(verbosity=2)
