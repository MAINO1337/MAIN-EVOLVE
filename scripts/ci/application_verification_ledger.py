#!/usr/bin/env python3
"""AVL: whole-repository source inventory and fail-closed dependency impact planner.
Declaration units are stable navigation labels, not claims of independent testability.
"""
import argparse, hashlib, hmac, json, os, re, subprocess, sys
from collections import defaultdict, deque
from pathlib import Path
import avl_runtime_evidence as avl_evidence

ROOT=Path(__file__).resolve().parents[2]
SCHEMA=1
SUFFIXES={".kt",".java",".xml",".kts",".gradle",".sql",".toml",".properties",".json",".yaml",".yml",".sh",".py",".aidl",".proto",".flo"}
PKG=re.compile(r"^\s*package\s+([\w.]+)",re.M)
IMP=re.compile(r"^\s*import\s+(?:static\s+)?([\w.*]+)",re.M)
DECL=re.compile(r"(?m)^\s*(?:(?:public|protected|private|internal|open|final|abstract|override|suspend|inline|data|sealed|enum|annotation|external|operator|infix|tailrec|const)\s+)*(class|interface|object|fun|val|var|record)\s+([A-Za-z_$][\w$]*)")
TEST=re.compile(r"@(?:org\.junit\.)?Test(?:\([^)]*\))?\s+(?:@[A-Za-z_.]+\s+)*(?:suspend\s+)?fun\s+(`([^`]+)`|([A-Za-z_]\w*))\s*\(")
JAVA_TEST=re.compile(r"@(?:org\.junit\.)?Test(?:\([^)]*\))?\s+(?:(?:public|protected|private|static|final|synchronized)\s+)*(?:void|[A-Za-z_$][\w$<>.?\[\]]*)\s+([A-Za-z_$][\w$]*)\s*\(")
JAVA_METHOD=re.compile(r"(?m)^\s*(?:@[A-Za-z_$][\w$.]*(?:\([^)]*\))?\s*)*(?:(?:public|protected|private|static|final|abstract|synchronized|native|default|strictfp)\s+)*(?:<[^>\n]+>\s+)?(void|[A-Za-z_$][\w$<>.?\[\]]*)\s+([A-Za-z_$][\w$]*)\s*\(([^)]*)\)\s*(?:throws\s+[^;{]+)?[;{]")

def digest(b): return hashlib.sha256(b).hexdigest()
def stable(path,kind,name): return kind+":"+digest((path+"\0"+kind+"\0"+name).encode())[:24]
def tracked(root):
    r=subprocess.run(["git","ls-files","-z"],cwd=root,check=True,capture_output=True)
    return sorted(root/x.decode() for x in r.stdout.split(b"\0") if x)
def category(p):
    s=p.as_posix().lower()
    if "/srctest/" in s or "/src/test/" in s or "/src/androidtest/" in s:return "tests"
    if "shizuku" in s:return "shizuku"
    if "/automation/" in s or "automate" in s or "macrodroid" in s or s.endswith(".flo"):return "automation"
    if "/data/" in s or any(x in p.name.lower() for x in ("dao","database","migration","entity","record")) or p.suffix==".sql":return "database"
    if "/ui/" in s or "activity" in p.name.lower() or "screen" in p.name.lower():return "ui"
    if "/res/" in s or p.suffix==".xml":return "resources"
    if p.suffix in {".kts",".gradle",".toml",".properties"} or s.startswith(("gradle/","buildsrc/","build-logic/")):return "gradle"
    if p.suffix in {".kt",".java"}:return "application"
    if s.startswith(".github/") or p.suffix in {".py",".sh",".yml",".yaml"}:return "ci-config"
    return "resource"
def declarations(path,src,rel):
    rows=[]; seen=defaultdict(int); pm=PKG.search(src); pkg=pm.group(1) if pm else ""
    for m in DECL.finditer(src):
        kind,name=m.group(1),m.group(2); n=seen[(kind,name)];seen[(kind,name)]+=1
        tail=re.sub(r"\s+"," ",src[m.end():m.end()+100].split("{",1)[0].split("=",1)[0]).strip()[:80]
        ordinal=f"#{n}" if n and kind not in ("fun","val","var") else ""
        signature=(":"+tail) if kind in ("fun","val","var") else ""
        q=(pkg+"." if pkg else "")+name+ordinal+signature
        rows.append({"id":stable(rel,kind,q),"path":rel,"kind":kind,"name":q,
                     "line":src.count("\n",0,m.start())+1,"independently_testable":False})
    if path.suffix == ".java":
        for m in JAVA_METHOD.finditer(src):
            return_type, name, params = m.group(1), m.group(2), re.sub(r"\s+", " ", m.group(3)).strip()
            preceding = list(re.finditer(r"\b(?:class|interface|enum|record)\s+([A-Za-z_$][\w$]*)", src[:m.start()]))
            owner = preceding[-1].group(1) if preceding else path.stem
            q=(pkg+"." if pkg else "")+owner+"."+name+"("+params+")"
            rows.append({"id":stable(rel,"java-method",q),"path":rel,"kind":"java-method","name":q,
                         "line":src.count("\n",0,m.start())+1,"independently_testable":False})
    if path.suffix==".xml":
        for tag in sorted(set(re.findall(r"<([A-Za-z_][\w:.-]*)(?:\s|>|/)",src))):
            q=path.stem+":"+tag;rows.append({"id":stable(rel,"xml-element",q),"path":rel,"kind":"xml-element","name":q,"line":None,"independently_testable":False})
    if path.suffix in (".kts",".gradle"):
        for m in re.finditer(r"(?m)^\s*(plugins|dependencies|tasks|configurations|android|sourceSets)\b",src):
            q=rel+":"+m.group(1);rows.append({"id":stable(rel,"gradle-block",q),"path":rel,"kind":"gradle-block","name":q,"line":src.count("\n",0,m.start())+1,"independently_testable":False})
    return rows
def closure_fingerprint(start, outgoing, hashes, conservative=False):
    closure={start}; queue=deque([start])
    while queue:
        node=queue.popleft()
        for dep in outgoing[node]:
            if dep not in closure: closure.add(dep); queue.append(dep)
    if conservative: closure.update(hashes)
    material=[(p,hashes.get(p,"MISSING")) for p in sorted(closure)]
    return digest(json.dumps(material,separators=(",",":")).encode()), sorted(closure)

def top_level_class_declarations(src):
    """Return class declarations at lexical brace depth zero, ignoring comments and strings."""
    depth_at = [0] * (len(src) + 1)
    code_at = [False] * (len(src) + 1)
    depth = 0
    state = "code"
    i = 0
    while i < len(src):
        depth_at[i] = depth
        code_at[i] = state == "code"
        ch = src[i]
        nxt = src[i + 1] if i + 1 < len(src) else ""
        if state == "line_comment":
            if ch == "\n":
                state = "code"
        elif state == "block_comment":
            if ch == "*" and nxt == "/":
                depth_at[i + 1] = depth
                i += 1
                state = "code"
        elif state == "triple_string":
            if src.startswith('"""', i):
                for j in range(i, min(i + 3, len(src))):
                    depth_at[j] = depth
                    code_at[j] = False
                i += 2
                state = "code"
        elif state == "double_string":
            if ch == "\\":
                if i + 1 < len(src):
                    depth_at[i + 1] = depth
                    code_at[i + 1] = False
                    i += 1
            elif ch == '"':
                state = "code"
        elif state == "single_string":
            if ch == "\\":
                if i + 1 < len(src):
                    depth_at[i + 1] = depth
                    code_at[i + 1] = False
                    i += 1
            elif ch == "'":
                state = "code"
        else:
            if ch == "/" and nxt == "/":
                state = "line_comment"
                depth_at[i + 1] = depth
                code_at[i + 1] = False
                i += 1
            elif ch == "/" and nxt == "*":
                state = "block_comment"
                depth_at[i + 1] = depth
                code_at[i + 1] = False
                i += 1
            elif ch == '"' and src.startswith('"""', i):
                state = "triple_string"
                for j in range(i + 1, min(i + 3, len(src))):
                    depth_at[j] = depth
                    code_at[j] = False
                i += 2
            elif ch == '"':
                state = "double_string"
            elif ch == "'":
                state = "single_string"
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth = max(0, depth - 1)
        i += 1
    depth_at[len(src)] = depth
    code_at[len(src)] = state == "code"
    return [
        match for match in re.finditer(r"\bclass\s+([A-Za-z_$][\w$]*)", src)
        if depth_at[match.start()] == 0 and code_at[match.start()]
    ]


def inventory(root=ROOT):
    files=[]; units=[]; ambiguous_test_files=[]
    for p in tracked(root):
        if not p.is_file():continue
        rel=p.relative_to(root).as_posix()
        if p.suffix not in SUFFIXES and rel not in ("gradlew","gradlew.bat") and not rel.startswith(("app/src/","gradle/","buildSrc/","build-logic/","scripts/ci/",".github/")):continue
        raw=p.read_bytes(); fp=digest(raw); cat=category(p)
        row={"id":stable(rel,"file",rel),"path":rel,"kind":"file","category":cat,"fingerprint":fp,"size":len(raw)}
        files.append(row);units.append(row)
        if p.suffix in (".kt",".java",".xml",".kts",".gradle",".sql"):
            src=raw.decode("utf-8","replace");units.extend({**d,"category":cat,"fingerprint":fp} for d in declarations(p,src,rel))
            if "/src/test/" in rel or "/src/androidTest/" in rel:
                pm=PKG.search(src)
                class_declarations=top_level_class_declarations(src)
                class_names=[decl.group(1) for decl in class_declarations]
                if "/src/test/" in rel and len(class_names) != 1:
                    ambiguous_test_files.append(rel)
                fallback_class=class_names[0] if class_names else p.stem
                method_matches=list(TEST.finditer(src)) if p.suffix==".kt" else list(JAVA_TEST.finditer(src))
                annotation_count=len(re.findall(r"@(?:org\.junit\.)?Test\b",src))
                if annotation_count != len(method_matches):
                    raise ValueError(f"Fail-closed AVL test discovery: {annotation_count} @Test annotations but {len(method_matches)} recognised methods in {rel}")
                for method_match in method_matches:
                    # Attribute each test to its nearest preceding class declaration.
                    # Multi-class test files otherwise assign later methods to class 1.
                    preceding=[decl for decl in class_declarations if decl.start()<method_match.start()]
                    owner=preceding[-1].group(1) if preceding else fallback_class
                    method=(method_match.group(2) or method_match.group(3)) if p.suffix==".kt" else method_match.group(1)
                    q=(pm.group(1)+"." if pm else "")+owner+"#"+method
                    units.append({"id":stable(rel,"test-method",q),"path":rel,"kind":"test-method","name":q,"category":"tests","fingerprint":fp,"independently_testable":False})
    bypkg=defaultdict(list); byname=defaultdict(list); main=[r["path"] for r in files if r["path"].startswith("app/src/main/") and Path(r["path"]).suffix in (".kt",".java")]
    symbols_by_path={}
    source_text={}
    for r in files:
        p=root/r["path"]
        if p.suffix not in (".kt",".java"):continue
        src=p.read_text(errors="replace"); source_text[r["path"]]=src
        m=PKG.search(src)
        symbols=[match.group(2) for match in DECL.finditer(src)]
        symbols_by_path[r["path"]]=symbols
        if m:bypkg[m.group(1)].append((r["path"],symbols))
        byname[p.stem].append(r["path"])
    edges=[]; uncertain=set()
    def is_test_source(path): return "/src/test/" in path or "/src/androidTest/" in path
    for r in files:
        p=root/r["path"]
        if p.suffix not in (".kt",".java"):continue
        src=source_text[r["path"]];m=PKG.search(src);deps=set()
        # Resolve same-package dependencies by referenced declaration names, not by
        # connecting every file in the package. Textual matching is conservative
        # (comments/strings can add edges) but prevents unrelated siblings poisoning cache scope.
        if m:
            for candidate,symbols in bypkg.get(m.group(1),[]):
                if candidate==r["path"] or (not is_test_source(r["path"]) and is_test_source(candidate)):
                    continue
                if any(re.search(r"\b"+re.escape(symbol)+r"\b",src) for symbol in symbols):
                    deps.add(candidate)
        if re.search(r"Class\.forName|ServiceLoader|loadClass|getDeclared(?:Method|Field|Constructor)|java\.lang\.reflect|kotlin\.reflect|ClassLoader|resources\.getIdentifier",src):
            uncertain.add(r["path"])
        for raw_import in IMP.findall(src):
            if not raw_import.startswith("com.maino.evolve"):continue
            if raw_import.endswith(".*"):
                candidates=bypkg.get(raw_import[:-2],[])
                matches=[path for path,symbols in candidates
                         if not (not is_test_source(r["path"]) and is_test_source(path))
                         and any(re.search(r"\b"+re.escape(symbol)+r"\b",src) for symbol in symbols)]
                if matches:deps.update(matches)
                else:
                    deps.update(path for path,_ in candidates if not is_test_source(path))
                    uncertain.add(r["path"])
                continue
            parts=raw_import.split(".")
            matches=[]
            for name in (parts[-1],parts[-2] if len(parts)>1 else parts[-1]):
                matches.extend(byname.get(name,[]))
            matches=sorted(set(path for path in matches
                               if is_test_source(r["path"]) or not is_test_source(path)))
            if len(matches)==1:deps.add(matches[0])
            elif matches:deps.update(matches)
            else:uncertain.add(r["path"])
        deps.discard(r["path"])
        if r["path"] in uncertain:deps.update(main)
        edges.extend({"from":r["path"],"to":d,"reason":"symbol-import"} for d in deps)
    shared_inputs=[]
    test_resources=[]
    for r in files:
        p=r["path"]
        is_global=(p.startswith((".github/","gradle/","buildSrc/","build-logic/")) or
                   p in ("gradlew","gradlew.bat","app/build.gradle.kts","build.gradle.kts","settings.gradle.kts","gradle.properties") or
                   p.startswith("app/schemas/"))
        is_main_resource=(p.endswith("AndroidManifest.xml") or
                          any(x in p for x in ("/src/main/res/","/src/main/assets/","/src/main/aidl/","/src/main/proto/")) or
                          p.endswith(".sql"))
        if is_global or is_main_resource: shared_inputs.append(p)
        if p.startswith(("app/src/test/resources/","app/src/test/assets/","app/src/test/res/",
                         "app/src/androidTest/resources/","app/src/androidTest/assets/","app/src/androidTest/res/")):
            test_resources.append(p)
    for source in main:
        for dependency in shared_inputs:
            if source != dependency: edges.append({"from":source,"to":dependency,"reason":"shared-config-schema-resource"})
    for r in files:
        p=r["path"]
        if ("/src/test/" in p or "/src/androidTest/" in p) and Path(p).suffix in (".kt",".java"):
            for dependency in shared_inputs + test_resources:
                if p != dependency: edges.append({"from":p,"to":dependency,"reason":"test-config-fixture-resource"})
    edges=list({(e["from"],e["to"],e["reason"]):e for e in edges}.values())
    edges.sort(key=lambda e:(e["from"],e["to"],e["reason"]))
    # A test fingerprint includes its transitive dependency closure and every shared
    # config/resource edge. This is the key anti-false-hit invariant.
    outgoing=defaultdict(set)
    for edge in edges: outgoing[edge["from"]].add(edge["to"])
    hashes={r["path"]:r["fingerprint"] for r in files}
    for unit in units:
        if unit["kind"]!="test-method": continue
        unit["fingerprint"],unit["dependency_paths"]=closure_fingerprint(unit["path"],outgoing,hashes,unit["path"] in uncertain)
    return {"schema":SCHEMA,"file_count":len(files),"unit_count":len(units),"files":files,"units":units,"edges":edges,"uncertain_files":sorted(uncertain),"ambiguous_test_files":sorted(ambiguous_test_files),"dependency_graph_sha256":digest(json.dumps(edges,sort_keys=True,separators=(",",":")).encode())}
def impact(old,new):
    a={x["path"]:x["fingerprint"] for x in old.get("files",[])};b={x["path"]:x["fingerprint"] for x in new.get("files",[])}
    changed={p for p in a.keys()|b.keys() if a.get(p)!=b.get(p)}
    reverse=defaultdict(set)
    for e in old.get("edges",[])+new.get("edges",[]):reverse[e["to"]].add(e["from"])
    affected=set(changed);q=deque(changed)
    while q:
        for parent in reverse[q.popleft()]:
            if parent not in affected:affected.add(parent);q.append(parent)
    return changed,affected
def path_change_details(old,new):
    before={x["path"]:x["fingerprint"] for x in old.get("files",[])}
    after={x["path"]:x["fingerprint"] for x in new.get("files",[])}
    removed=set(before)-set(after);added=set(after)-set(before)
    added_by_hash=defaultdict(list)
    for path in added: added_by_hash[after[path]].append(path)
    renamed=[];renamed_old=set();renamed_new=set()
    for old_path in sorted(removed):
        candidates=sorted(added_by_hash.get(before[old_path],[]))
        if candidates:
            new_path=candidates[0]
            renamed.append({"from":old_path,"to":new_path,"fingerprint":before[old_path]})
            renamed_old.add(old_path);renamed_new.add(new_path)
    deleted=sorted(removed-renamed_old)
    return {"deleted_paths":deleted,"renamed_paths":renamed}

def payload(r):return json.dumps({k:v for k,v in r.items() if k!="integrity_hmac_sha256"},sort_keys=True,separators=(",",":")).encode()
def sign(r,key):
    if not key:raise ValueError("AVL_HMAC_KEY required to sign verification evidence")
    x=dict(r);x["integrity_hmac_sha256"]=hmac.new(key.encode(),payload(x),hashlib.sha256).hexdigest();return x
def valid(r,key):
    sig=r.get("integrity_hmac_sha256")
    return bool(key and isinstance(sig,str) and hmac.compare_digest(sig,hmac.new(key.encode(),payload(r),hashlib.sha256).hexdigest()))
def plan(current,baseline=None,key=""):
    has_baseline=baseline is not None
    old=baseline or {"files":[],"edges":[],"evidence":[]};changed,affected=impact(old,current)
    path_details=path_change_details(old,current) if has_baseline else {"deleted_paths":[],"renamed_paths":[]}
    evidence={(e.get("test_id"),e.get("fingerprint")):e for e in old.get("evidence",[]) if valid(e,key) and e.get("outcome")=="success"}
    tests=[u for u in current["units"] if u["kind"]=="test-method"];run=[];cached=[]
    for t in tests:
        ev=evidence.get((t["id"],t["fingerprint"])) if t["path"] not in affected else None
        if ev:cached.append({"test_id":t["id"],"fingerprint":t["fingerprint"],"verification_state":"TESTED","execution_state":"CACHED"})
        else:run.append({"test_id":t["id"],"path":t["path"],"fingerprint":t["fingerprint"],"selector":t["name"],"verification_state":"INVALIDATED" if has_baseline and t["path"] in affected else "UNTESTED","execution_state":"PENDING"})
    if current["uncertain_files"]:
        run=[{"test_id":t["id"],"path":t["path"],"fingerprint":t["fingerprint"],"selector":t["name"],"verification_state":"INVALIDATED","execution_state":"PENDING"} for t in tests];cached=[]
    cached_by_id={x["test_id"]:x for x in cached}
    for unit in current["units"]:
        unit["verification_state"]="INVALIDATED" if has_baseline and unit["path"] in affected else "UNTESTED"
        unit["execution_state"]="CACHED" if unit.get("kind")=="test-method" and unit["id"] in cached_by_id else "NOT_EXECUTED"
    return {"changed_paths":sorted(changed),"affected_paths":sorted(affected),"deleted_paths":path_details["deleted_paths"],"renamed_paths":path_details["renamed_paths"],"deleted_units":[{"unit_id":stable(path,"file",path),"path":path,"kind":"deleted-file","verification_state":"INVALIDATED","execution_state":"NOT_APPLICABLE"} for path in path_details["deleted_paths"]],"renamed_units":[{"unit_id":stable(item["from"],"file",item["from"]),"path":item["from"],"kind":"renamed-file","renamed_to":item["to"],"verification_state":"INVALIDATED","execution_state":"NOT_APPLICABLE"} for item in path_details["renamed_paths"]],"selection_mode":"full-fallback" if current["uncertain_files"] else ("dependency-impact" if has_baseline else "initial-full"),"selected_tests":run,"cached_tests":cached,"warning":"Declaration units are inventory labels; execution remains class-atomic and file-level conservative where needed."}
def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--output",type=Path)
    ap.add_argument("--baseline",type=Path,help="Prior AVL inventory JSON for path-level impact comparison")
    ap.add_argument("--plan-output",type=Path)
    ap.add_argument("--evidence-baseline",type=Path,help="GitHub-verified durable AVL evidence manifest")
    ap.add_argument("--shard",choices=sorted(avl_evidence.SHARD_COMMANDS))
    ap.add_argument("--class-plan-output",type=Path)
    ap.add_argument("--emit-gradle-filters",action="store_true")
    ap.add_argument("--evidence-output",type=Path)
    ap.add_argument("--junit-root",type=Path)
    ap.add_argument("--source-sha",default=os.environ.get("GITHUB_SHA","local"))
    ap.add_argument("--run-id",default=os.environ.get("GITHUB_RUN_ID","0"))
    ap.add_argument("--run-attempt",default=os.environ.get("GITHUB_RUN_ATTEMPT","1"))
    ap.add_argument("--key-env",default="AVL_HMAC_KEY")
    args=ap.parse_args()
    cur=inventory()
    baseline_payload=None
    if args.baseline and args.baseline.exists():
        try:
            baseline_payload=json.loads(args.baseline.read_text())
        except (OSError,json.JSONDecodeError) as exc:
            print(f"AVL baseline unavailable or corrupt; fail-closed initial inventory: {exc}",file=sys.stderr)
    base=baseline_payload.get("inventory",baseline_payload) if isinstance(baseline_payload,dict) else baseline_payload
    pl=plan(cur,base,os.environ.get(args.key_env,""))
    obj={"inventory":cur,"plan":pl}
    if args.output:
        args.output.parent.mkdir(parents=True,exist_ok=True)
        args.output.write_text(json.dumps(obj,indent=2,sort_keys=True)+"\n")
    if args.plan_output:
        args.plan_output.parent.mkdir(parents=True,exist_ok=True)
        args.plan_output.write_text(json.dumps(pl,indent=2,sort_keys=True)+"\n")
    class_plan=None
    if args.shard:
        runtime=avl_evidence.runtime_descriptor(args.shard,root=ROOT)
        command=avl_evidence.command_descriptor(args.shard)
        evidence_base=json.loads(args.evidence_baseline.read_text()) if args.evidence_baseline and args.evidence_baseline.exists() else {"records":[]}
        class_plan=avl_evidence.build_class_plan(
            cur["units"],args.shard,runtime,command,evidence_base,
            changed_paths=[],uncertain_paths=cur["uncertain_files"],ambiguous_test_files=cur["ambiguous_test_files"])
        if args.class_plan_output:
            args.class_plan_output.parent.mkdir(parents=True,exist_ok=True)
            args.class_plan_output.write_text(json.dumps(class_plan,indent=2,sort_keys=True)+"\n")
        if args.emit_gradle_filters:
            print(json.dumps(avl_evidence.gradle_test_filters(class_plan)))
            return 0
    if args.evidence_output:
        if not args.shard or not args.junit_root:
            ap.error("--evidence-output requires --shard and --junit-root")
        runtime=avl_evidence.runtime_descriptor(args.shard,root=ROOT)
        command=avl_evidence.command_descriptor(args.shard)
        evidence_base=json.loads(args.evidence_baseline.read_text()) if args.evidence_baseline and args.evidence_baseline.exists() else {"records":[]}
        manifest=avl_evidence.build_evidence(cur["units"],args.junit_root,args.shard,
            runtime,command,args.source_sha,args.run_id,args.run_attempt,evidence_base)
        args.evidence_output.parent.mkdir(parents=True,exist_ok=True)
        args.evidence_output.write_text(json.dumps(manifest,sort_keys=True,separators=(",",":"))+"\n")
    print(json.dumps({"files":cur["file_count"],"units":cur["unit_count"],
        "edges":len(cur["edges"]),"selected":len(pl["selected_tests"]),
        "cached":len(pl["cached_tests"]),"uncertain":len(cur["uncertain_files"]),
        "class_plan_selected":len(class_plan["selected_classes"]) if class_plan else None,
        "class_plan_cached":len(class_plan["cached_classes"]) if class_plan else None},sort_keys=True))
    return 0
if __name__=="__main__":raise SystemExit(main())
