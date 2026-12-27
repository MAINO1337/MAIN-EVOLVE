import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from collections import defaultdict
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
for name in ("avl_runtime_evidence", "aggregate_avl_evidence"):
    spec = importlib.util.spec_from_file_location(name, HERE / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    globals()[name.upper()] = module

R = AVL_RUNTIME_EVIDENCE
G = AGGREGATE_AVL_EVIDENCE


class AggregateAvlTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.evidence = self.root / "evidence"
        self.evidence.mkdir()
        self.debug = self.root / "debug"
        self.release = self.root / "release"
        self.debug.mkdir()
        self.release.mkdir()
        self.source = "merge-sha-123"
        self.run_id = 77
        self.attempt = 2
        self.units = [
            {"id":"engine-file","kind":"file","path":"src/main/Engine.kt"},
            {"id":"data-file","kind":"file","path":"src/main/Store.kt"},
            {"id":"engine-test-file","kind":"file","path":"src/test/EngineTest.kt"},
            {"id":"data-test-file","kind":"file","path":"src/test/StoreTest.kt"},
            {"id":"e1","kind":"test-method","name":"com.maino.evolve.engine.EngineTest#starts",
             "path":"src/test/EngineTest.kt","fingerprint":"engine-test-fp",
             "dependency_paths":["src/test/EngineTest.kt","src/main/Engine.kt"]},
            {"id":"d1","kind":"test-method","name":"com.maino.evolve.data.StoreTest#loads",
             "path":"src/test/StoreTest.kt","fingerprint":"data-test-fp",
             "dependency_paths":["src/test/StoreTest.kt","src/main/Store.kt"]},
        ]
        self.inventory = {"inventory":{"schema":1,"units":self.units,"edges":[
            {"from":"src/test/EngineTest.kt","to":"src/main/Engine.kt","reason":"test-dependency"},
            {"from":"src/test/StoreTest.kt","to":"src/main/Store.kt","reason":"test-dependency"}],
            "files":[{"path":"src/main/Engine.kt","fingerprint":"e"},
                     {"path":"src/main/Store.kt","fingerprint":"d"}],
            "file_count":4,"unit_count":6,"dependency_graph_sha256":"graph-sha"},
            "plan":{"deleted_units":[],"renamed_units":[]}}
        self.groups = R.class_groups(self.units)
        self.manifests = {}
        for shard in G.JVM_SHARDS:
            classes = {c for c in self.groups if R.shard_for_classname(c) == shard}
            manifest = self.make_manifest(shard, classes)
            path = self.evidence / f"avl-evidence-{shard}.json"
            path.write_text(json.dumps(manifest))
            self.manifests[shard] = path
        self.write_junit(self.debug, "Debug")
        self.write_junit(self.release, "Release")

    def tearDown(self):
        self.temp.cleanup()

    def make_manifest(self, shard, classes):
        runtime = {"java":"17","gradle":"8.9","shard":shard}
        command = {"task":":app:testDebugUnitTest","shard":shard}
        records = []
        for classname in sorted(classes):
            methods = self.groups[classname]
            method_results = []
            for method in methods:
                method_results.append({"test_id":method["test_id"],"method":method["method"],
                    "fingerprint":G.sha256_json({"test_id":method["test_id"],
                        "source_fingerprint":method["source_fingerprint"],
                        "runtime_sha256":G.sha256_json(runtime),
                        "command_sha256":G.sha256_json(command)}),
                    "outcome":"success","observed_cases":1,"failures":0,"errors":0,"skipped":0})
            record = {"schema":1,"class":classname,"test_ids":[x["test_id"] for x in methods],
                "method_results":method_results,"fingerprint":R.class_fingerprint(classname,methods,runtime,command),
                "runtime_sha256":G.sha256_json(runtime),"command_sha256":G.sha256_json(command),
                "outcome":"success","execution_state":"EXECUTED","expected_methods":len(methods),
                "observed_cases":len(methods),"failures":0,"errors":0,"skipped":0,
                "source_sha":self.source,"workflow_run_id":self.run_id,"workflow_run_attempt":self.attempt,
                "shard":shard,"junit_sha256":"junit-sha"}
            record["integrity_sha256"]=G.record_integrity(record)
            records.append(record)
        manifest={"schema":1,"source_sha":self.source,"workflow_run_id":self.run_id,
            "workflow_run_attempt":self.attempt,"shard":shard,"runtime":runtime,"command":command,
            "records":records,"unit_states":[]}
        manifest["integrity_sha256"]=G.sha256_json(manifest)
        return manifest

    def write_junit(self, root, variant):
        by_class = defaultdict(list)
        for classname, methods in self.groups.items():
            for method in methods:
                by_class[classname].append(method["method"])
        for classname, names in by_class.items():
            suite=ET.Element("testsuite",name=classname,tests=str(len(names)),failures="0",errors="0",skipped="0")
            for name in names:
                ET.SubElement(suite,"testcase",classname=classname,name=name,time="0.001")
            safe=classname.replace(".","_")
            ET.ElementTree(suite).write(root/f"TEST-{safe}.xml",encoding="unicode")

    def consolidate(self, android=None):
        return G.consolidate(self.inventory,self.evidence,self.debug,self.release,
            self.source,self.run_id,self.attempt,android)

    def test_consolidates_all_jvm_shards_and_release_safety(self):
        ledger=self.consolidate()
        self.assertEqual(ledger["jvm"]["class_count"],2)
        self.assertEqual(ledger["jvm"]["test_methods"],2)
        self.assertEqual(ledger["jvm"]["debug"]["test_cases"],2)
        self.assertEqual(ledger["jvm"]["release_full_suite_safety"]["test_cases"],2)
        states={x["unit_id"]:x for x in ledger["unit_states"]}
        self.assertEqual(states["e1"]["verification_state"],"TESTED")
        self.assertEqual(states["d1"]["verification_state"],"TESTED")
        self.assertEqual(states["engine-file"]["verification_state"],"TESTED")
        self.assertEqual(states["data-file"]["verification_state"],"TESTED")
        self.assertEqual(ledger["android_instrumentation"]["status"],"NOT_AVAILABLE")
        self.assertEqual(ledger["integrity_sha256"],G.sha256_json({k:v for k,v in ledger.items() if k!="integrity_sha256"}))

    def test_missing_shard_manifest_fails_closed(self):
        (self.evidence/"avl-evidence-data.json").unlink()
        with self.assertRaisesRegex(ValueError,"Expected exactly one data"):
            self.consolidate()

    def test_manifest_digest_corruption_fails_closed(self):
        path=self.manifests["engine"]
        doc=json.loads(path.read_text());doc["records"][0]["outcome"]="failure";path.write_text(json.dumps(doc))
        with self.assertRaisesRegex(ValueError,"manifest integrity mismatch"):
            self.consolidate()

    def test_per_method_fingerprint_tampering_fails_closed(self):
        path=self.manifests["engine"]
        doc=json.loads(path.read_text());doc["records"][0]["method_results"][0]["fingerprint"]="wrong"
        doc["records"][0]["integrity_sha256"]=G.record_integrity(doc["records"][0])
        doc["integrity_sha256"]=G.sha256_json({k:v for k,v in doc.items() if k!="integrity_sha256"})
        path.write_text(json.dumps(doc))
        with self.assertRaisesRegex(ValueError,"invalid per-test evidence"):
            self.consolidate()

    def test_release_suite_missing_method_fails_closed(self):
        for path in self.release.glob("*.xml"): path.unlink()
        self.write_junit(self.release,"Release")
        path=next(self.release.glob("*.xml"))
        root=ET.parse(path).getroot()
        case=root.find("testcase")
        root.remove(case)
        root.set("tests","0")
        ET.ElementTree(root).write(path,encoding="unicode")
        with self.assertRaisesRegex(ValueError,"class set mismatch|method set mismatch"):
            self.consolidate()


if __name__ == "__main__":
    unittest.main(verbosity=2)
