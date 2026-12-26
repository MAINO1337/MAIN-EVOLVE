import argparse,json,re,subprocess,sys,xml.etree.ElementTree as ET
from pathlib import Path
from classify_gradle_failure import classify_failure
WATCHDOG=Path(__file__).with_name("gradle_inactivity_watchdog.py")
METHOD=re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*$")
def failed_selectors(folder,limit=10):
 found={}
 for report in sorted(folder.glob("*.xml")):
  try:root=ET.parse(report).getroot()
  except (ET.ParseError,OSError):continue
  for case in root.iter("testcase"):
   if case.find("failure") is None and case.find("error") is None:continue
   cls=(case.get("classname") or "").strip();name=(case.get("name") or "").strip()
   if not cls:continue
   selector=f"{cls}.{name}" if METHOD.fullmatch(name) else cls
   found[selector]={"selector":selector,"class":cls,"name":name,"report":report.name}
 return list(found.values())[:limit]
def main():
 p=argparse.ArgumentParser();p.add_argument("--report-dir",type=Path,required=True);p.add_argument("--task",required=True);p.add_argument("--output",type=Path,default=Path("app/build/ci-diagnostics/junit-replay.json"));p.add_argument("--max-tests",type=int,default=10);a=p.parse_args()
 failures=failed_selectors(a.report_dir,max(1,min(a.max_tests,25)));a.output.parent.mkdir(parents=True,exist_ok=True)
 if not failures:
  a.output.write_text(json.dumps({"status":"not_run","reason":"No parseable failed JUnit cases.","diagnostic_only":True,"original_failure_remains_authoritative":True},indent=2)+"\n")
  print("JUNIT_REPLAY: no failed testcases found.");return 0
 selectors=[x["selector"] for x in failures];cmd=["gradle","--build-cache","--parallel","--max-workers=1",a.task]
 for selector in selectors:cmd.extend(["--tests",selector])
 cmd.extend(["--stacktrace","--console=plain"])
 wrapped=[sys.executable,str(WATCHDOG),"--inactivity-seconds","300","--per-test-seconds","3000","--max-runtime-seconds","900","--terminate-grace-seconds","10","--",*cmd]
 logpath=a.output.with_suffix(".log");print("JUNIT_REPLAY: "+", ".join(selectors),flush=True)
 proc=subprocess.Popen(wrapped,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,errors="replace",bufsize=1)
 with logpath.open("w",encoding="utf-8") as log:
  for line in proc.stdout:sys.stdout.write(line);sys.stdout.flush();log.write(line);log.flush()
  code=proc.wait()
 classification=classify_failure(logpath.read_text(encoding="utf-8",errors="replace"),code)
 status="not_reproduced" if code==0 else ("reproduced" if classification["category"]=="unit_test_failure" else "replay_infrastructure_or_build_failure")
 report={"status":status,"original_failures":failures,"selectors":selectors,"replay_exit_code":code,"replay_classification":classification,"log":str(logpath),"diagnostic_only":True,"original_failure_remains_authoritative":True}
 a.output.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8");print(f"JUNIT_REPLAY_RESULT: {status}; original CI failure is unchanged.");return 0
if __name__=="__main__":raise SystemExit(main())
