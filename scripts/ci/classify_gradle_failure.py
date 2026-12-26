import argparse,json,re
from datetime import datetime,timezone
from pathlib import Path
RULES=[
("out_of_memory",r"OutOfMemoryError|Java heap space|GC overhead limit exceeded|unable to create native thread",False,"JVM memory exhaustion."),
("dependency_resolution",r"Could not GET|Could not HEAD|UnknownHostException|Connection timed out|Read timed out|HTTP 429|HTTP 5\d\d",True,"Transient dependency transport; one refresh-dependencies retry is permitted."),
("dependency_configuration_failure",r"Could not resolve all files|Could not find .* required by|No matching variant of",False,"Dependency coordinates or variant configuration failed; inspect repositories and versions."),
("gradle_daemon_crash",r"Gradle build daemon disappeared unexpectedly|DaemonDisappearedException|daemon has disappeared",True,"Gradle daemon crash; one clean single-worker retry is permitted."),
("aidl_generation",r"Unresolved reference ['\"]?IDeviceControlService|IDeviceControlService.*(unresolved|not found)",False,"AIDL generation/import failure; repair source or buildFeatures.aidl."),
("unit_test_failure",r"There were failing tests|>\s+.+\s+FAILED\s*$|AssertionError|ComparisonFailure",False,"JUnit failure; replay failed selectors for diagnosis."),
("android_sdk_failure",r"SDK location not found|Failed to find Build Tools|No installed build tools found",False,"Android SDK/toolchain failure."),
("kotlin_compile_failure",r"e: file:.*:\d+:\d+|CompilationErrorException|Compilation error\. See log",False,"Kotlin compilation failure."),
("java_compile_failure",r"error: .*\.java:|\.java:\d+:\s*error:|Compilation failed; see compiler error",False,"Java compilation failure.")]
def classify_failure(text,code):
 if code==0:return {"category":"success","retryable":False,"summary":"Gradle completed successfully."}
 for name,marker in [("inactivity_timeout","WATCHDOG_INACTIVITY_TIMEOUT"),("test_timeout","WATCHDOG_TEST_TIMEOUT"),("runtime_timeout","WATCHDOG_RUNTIME_TIMEOUT"),("external_cancellation","WATCHDOG_EXTERNAL_CANCELLATION")]:
  if marker in text:return {"category":name,"retryable":False,"summary":marker+"; no automatic retry."}
 for name,pattern,retry,summary in RULES:
  if re.search(pattern,text,re.I|re.M):
   if name=="gradle_daemon_crash" and re.search(RULES[0][1],text,re.I):return {"category":"out_of_memory","retryable":False,"summary":RULES[0][3]}
   return {"category":name,"retryable":retry,"summary":summary}
 return {"category":"gradle_failure","retryable":False,"summary":f"Gradle exited {code}; no safe recovery rule matched."}
def main():
 p=argparse.ArgumentParser();p.add_argument("--log",type=Path,required=True);p.add_argument("--exit-code",type=int,required=True);p.add_argument("--report",type=Path,required=True);a=p.parse_args();text=a.log.read_text(encoding="utf-8",errors="replace") if a.log.exists() else "";r=classify_failure(text,a.exit_code);report={"generated_at":datetime.now(timezone.utc).isoformat(),"exit_code":a.exit_code,**r,"tail":text.splitlines()[-80:]};a.report.parent.mkdir(parents=True,exist_ok=True);a.report.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8");print("CI_FAULT_CLASSIFICATION: "+r["category"]);print(r["summary"]);return 0
if __name__=="__main__":raise SystemExit(main())
