#!/usr/bin/env python3
"""Build a JUnit timing profile and recommend balanced, duration-aware JVM shards."""
import argparse,json,math,xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path
PACKAGE_ROOTS=("com.maino.evolve.automation","com.maino.evolve.data","com.maino.evolve.engine","com.maino.evolve.observer","com.maino.evolve.terminal","com.maino.evolve.compat")
def package_for(classname):
 for root in PACKAGE_ROOTS:
  if classname==root or classname.startswith(root+"."):return root
 return classname.rpartition(".")[0] or "(default)"
def read_case_durations(report_root):
 cases={};reports=0
 if not report_root.exists():return cases,reports
 for path in sorted(report_root.rglob("*.xml")):
  try:root=ET.parse(path).getroot()
  except (ET.ParseError,OSError):continue
  reports+=1
  for case in root.iter("testcase"):
   classname=(case.get("classname") or "").strip();name=(case.get("name") or "").strip()
   if not classname or not name:continue
   try:seconds=max(0.0,float(case.get("time","0")))
   except ValueError:seconds=0.0
   key=(classname,name);cases[key]=max(cases.get(key,0.0),seconds)
 return cases,reports
def lpt_partition(classes,shard_count):
 count=max(1,min(shard_count,len(classes)));buckets=[[] for _ in range(count)];loads=[0.0]*count
 for classname,seconds in sorted(classes,key=lambda x:(-x[1],x[0])):
  index=min(range(count),key=lambda i:(loads[i],i));buckets[index].append(classname);loads[index]+=seconds
 return [{"shard":i+1,"estimated_seconds":round(loads[i],3),"classes":buckets[i]} for i in range(count)]
def build_profile(report_root,target_seconds=600,max_shards=4):
 cases,reports=read_case_durations(report_root);by_class=defaultdict(float)
 for (classname,_),seconds in cases.items():by_class[classname]+=seconds
 by_package=defaultdict(list)
 for classname,seconds in by_class.items():by_package[package_for(classname)].append((classname,seconds))
 packages={}
 for package,classes in sorted(by_package.items()):
  total=sum(s for _,s in classes);count=max(1,min(max_shards,len(classes),math.ceil(total/max(1,target_seconds))))
  packages[package]={"class_count":len(classes),"total_seconds":round(total,3),"recommended_shards":count,"shards":lpt_partition(classes,count)}
 slowest=sorted(({"class":n,"seconds":round(s,3)} for n,s in by_class.items()),key=lambda x:(-x["seconds"],x["class"]))[:10]
 total=sum(by_class.values())
 return {"status":"ready" if cases and total>0 else "no_timing_data","report_count":reports,"testcase_count":len(cases),"class_count":len(by_class),"total_seconds":round(total,3),"target_shard_seconds":target_seconds,"max_shards":max_shards,"packages":packages,"slowest_classes":slowest}
def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument("--report-root",type=Path,required=True);p.add_argument("--output",type=Path,required=True);p.add_argument("--target-seconds",type=int,default=600);p.add_argument("--max-shards",type=int,default=4);a=p.parse_args()
 profile=build_profile(a.report_root,a.target_seconds,a.max_shards);a.output.parent.mkdir(parents=True,exist_ok=True);a.output.write_text(json.dumps(profile,indent=2,sort_keys=True)+"\n",encoding="utf-8")
 print(f"CI_TEST_TIMING_PROFILE: {profile['status']} classes={profile['class_count']} total_seconds={profile['total_seconds']}")
 for package,result in sorted(profile["packages"].items(),key=lambda x:-x[1]["total_seconds"]):print(f"CI_SHARD_RECOMMENDATION: {package} -> {result['recommended_shards']} shard(s), {result['total_seconds']}s")
 return 0
if __name__=="__main__":raise SystemExit(main())
