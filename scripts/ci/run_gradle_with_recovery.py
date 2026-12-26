import argparse,json,os,subprocess,sys,time
from pathlib import Path
from classify_gradle_failure import classify_failure
WATCHDOG=Path(__file__).with_name("gradle_inactivity_watchdog.py")
def retry_command_for(category,command):
 if category=="dependency_resolution":return [*command,"--refresh-dependencies"]
 if category=="gradle_daemon_crash":return [x for x in command if not x.startswith("--max-workers=")]+["--no-daemon","--max-workers=1"]
 return None
def run_attempt(command,index,folder,idle,per_test,runtime):
 logpath=folder/f"gradle-attempt-{index}.log"
 wrapped=[sys.executable,str(WATCHDOG),"--inactivity-seconds",str(idle),"--per-test-seconds",str(per_test),"--max-runtime-seconds",str(runtime),"--terminate-grace-seconds","10","--",*command]
 env=os.environ.copy();env.pop("GITHUB_OUTPUT",None);start=time.monotonic()
 with logpath.open("w",encoding="utf-8") as log:
  proc=subprocess.Popen(wrapped,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,errors="replace",bufsize=1,env=env)
  for line in proc.stdout:
   sys.stdout.write(line);sys.stdout.flush();log.write(line);log.flush()
  code=proc.wait()
 elapsed=round(time.monotonic()-start,2);text=logpath.read_text(encoding="utf-8",errors="replace");result=classify_failure(text,code)
 report={"attempt":index,"command":command,"elapsed_seconds":elapsed,"exit_code":code,**result,"log":str(logpath)}
 (folder/f"gradle-attempt-{index}.json").write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
 return report
def write_outputs(values):
 path=os.environ.get("GITHUB_OUTPUT")
 if path:
  with open(path,"a",encoding="utf-8") as f:
   for k,v in values.items():f.write(f"{k}={v}\n")
def main():
 p=argparse.ArgumentParser();p.add_argument("--shard",required=True);p.add_argument("--log-dir",type=Path,default=Path("app/build/ci-diagnostics"));p.add_argument("--inactivity-seconds",type=int,default=300);p.add_argument("--per-test-seconds",type=int,default=3000);p.add_argument("--max-runtime-seconds",type=int,default=3600);p.add_argument("--total-budget-seconds",type=int,default=3900);p.add_argument("command",nargs=argparse.REMAINDER);a=p.parse_args()
 cmd=a.command[1:] if a.command and a.command[0]=="--" else a.command
 if not cmd:p.error("Gradle command required after --")
 a.log_dir.mkdir(parents=True,exist_ok=True);start=time.monotonic()
 attempts=[run_attempt(cmd,1,a.log_dir,a.inactivity_seconds,a.per_test_seconds,a.max_runtime_seconds)];first=attempts[0];decision="not_needed" if first["exit_code"]==0 else "not_retryable"
 if first["exit_code"] and first["retryable"]:
  remaining=int(a.total_budget_seconds-(time.monotonic()-start));retry=retry_command_for(first["category"],cmd)
  if retry and remaining>=300:
   if first["category"]=="gradle_daemon_crash":
    try:subprocess.run(["gradle","--stop"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=False,timeout=30)
    except (OSError,subprocess.TimeoutExpired):print("::warning::Gradle daemon stop did not complete; bounded retry continues.")
    decision="one_clean_single_worker_retry"
   else:decision="one_refresh_dependencies_retry"
   attempts.append(run_attempt(retry,2,a.log_dir,a.inactivity_seconds,a.per_test_seconds,min(a.max_runtime_seconds,remaining)))
  else:decision="retry_skipped_insufficient_budget"
 final=attempts[-1];recovered=len(attempts)==2 and final["exit_code"]==0
 if final["exit_code"]==0:kind,category="none",("recovered_transient" if recovered else "success")
 elif final["category"] in {"inactivity_timeout","test_timeout","runtime_timeout","external_cancellation"}:kind,category=final["category"],final["category"]
 else:kind,category="gradle_failure",final["category"]
 summary={"shard":a.shard,"attempts":attempts,"retry_decision":decision,"retry_succeeded":recovered,"final_exit_code":final["exit_code"],"final_failure_kind":kind,"final_failure_category":category,"original_failure_remains_authoritative":not recovered and final["category"]=="unit_test_failure"}
 out=a.log_dir/f"gradle-recovery-{a.shard}.json";out.write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")
 write_outputs({"failure_kind":kind,"failure_category":category,"retry_attempted":str(len(attempts)==2).lower(),"retry_succeeded":str(recovered).lower()})
 print(f"CI_RECOVERY_SUMMARY: shard={a.shard} attempts={len(attempts)} decision={decision} final={category}");print(f"CI_FAULT_REPORT: {out}")
 return final["exit_code"]
if __name__=="__main__":raise SystemExit(main())
