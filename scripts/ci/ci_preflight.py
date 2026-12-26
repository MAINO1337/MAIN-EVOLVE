#!/usr/bin/env python3
"""Fast source/configuration checks before expensive Gradle jobs."""
import argparse,json,re,sys
from pathlib import Path
SHARDS={"automation":("com.maino.evolve.automation",),"data":("com.maino.evolve.data",),"engine":("com.maino.evolve.engine",),"observer-terminal":("com.maino.evolve.observer","com.maino.evolve.terminal"),"compat":("com.maino.evolve.compat",),"compat":("com.maino.evolve.compat",)}
def validate_repository(root:Path)->dict:
 errors=[];counts={k:0 for k in SHARDS};app=root/"app";gradle=(app/"build.gradle.kts").read_text(encoding="utf-8") if (app/"build.gradle.kts").exists() else ""
 gradle=re.sub(r"/\*.*?\*/|//[^\n]*","",gradle,flags=re.S);aidl_root=app/"src/main/aidl";aidl=list(aidl_root.rglob("*.aidl")) if aidl_root.exists() else [];feature=re.search(r"\bbuildFeatures\s*\{([^}]*)\}",gradle,re.S);enabled=bool(feature and re.search(r"\baidl\s*=\s*true\b",feature.group(1)))
 if aidl and not enabled:errors.append(f"Found {len(aidl)} AIDL file(s), but app/build.gradle.kts does not enable buildFeatures.aidl = true inside buildFeatures.")
 for base in (app/"src/main/java",app/"src/main/kotlin"):
  if base.exists():
   for src in base.rglob("*"):
    if src.suffix not in {".kt",".java"}:continue
    text=src.read_text(encoding="utf-8",errors="replace")
    for imported in re.findall(r"^\s*import\s+([\w.]+)\s*$",text,re.M):
     if imported.endswith("IDeviceControlService"):
      package,_,name=imported.rpartition(".");expected=aidl_root/Path(*package.split("."))/f"{name}.aidl"
      if not expected.exists():errors.append(f"{src.relative_to(root)} imports {imported}, but {expected.relative_to(root)} is missing.")
 testroot=app/"src/test/java";tests=[p for p in testroot.rglob("*") if p.suffix in {".kt",".java"}] if testroot.exists() else []
 if not tests:errors.append("No JVM test sources found under app/src/test/java.")
 for path in tests:
  text=path.read_text(encoding="utf-8",errors="replace");m=re.search(r"^\s*package\s+([\w.]+)",text,re.M)
  if not m:errors.append(f"{path.relative_to(root)} has no package declaration.");continue
  pkg=m.group(1);owners=[k for k,roots in SHARDS.items() if any(pkg==r or pkg.startswith(r+".") for r in roots)]
  if len(owners)!=1:errors.append(f"Unassigned or ambiguous JVM test package '{pkg}' in {path.relative_to(root)}.")
  else:counts[owners[0]]+=1
 return {"ok":not errors,"aidl_sources":len(aidl),"jvm_test_sources":len(tests),"shard_source_counts":counts,"errors":errors}
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument("--root",type=Path,default=Path(__file__).resolve().parents[2]);p.add_argument("--json-output",type=Path);a=p.parse_args();r=validate_repository(a.root.resolve());s=json.dumps(r,indent=2,sort_keys=True);print(s)
 if a.json_output:a.json_output.parent.mkdir(parents=True,exist_ok=True);a.json_output.write_text(s+"\n",encoding="utf-8")
 for e in r["errors"]:print(f"::error::{e}",file=sys.stderr)
 return 0 if r["ok"] else 1
if __name__=="__main__":raise SystemExit(main())
