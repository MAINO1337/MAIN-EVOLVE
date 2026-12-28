#!/usr/bin/env python3
"""Conservative method-level content fingerprints for MAINO EVOLVE JVM tests."""
from __future__ import annotations
import argparse, hashlib, json, os, re, subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEST_ROOTS = (ROOT / "app/src/test/java", ROOT / "app/src/test/kotlin")
PROD_ROOTS = (ROOT / "app/src/main/java", ROOT / "app/src/main/kotlin")
GLOBAL_INPUTS = ("app/build.gradle.kts", "build.gradle.kts", "settings.gradle.kts",
 "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties",
 "gradle.properties", "gradlew", "app/src/main/AndroidManifest.xml")
IMPORT_RE = re.compile(r"^\s*import\s+([\w.]+)(\*)?\s*$", re.M)
PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)", re.M)
CLASS_RE = re.compile(r"\bclass\s+(\w+)")
TEST_RE = re.compile(r"@Test(?:\([^)]*\))?\s+(?:@[\w.]+\s+)*(?:suspend\s+)?fun\s+(?:([A-Za-z_]\w*)|\x60([^\x60]+)\x60)\s*\(", re.M)

def tracked_files():
    result = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, check=True, capture_output=True)
    return [ROOT / p.decode() for p in result.stdout.split(b"\0") if p]

def package_of(path):
    try: text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeError): return ""
    match = PACKAGE_RE.search(text)
    return match.group(1) if match else ""

def production_files(files):
    roots = tuple(p.resolve() for p in PROD_ROOTS)
    return [p for p in files if p.is_file() and p.suffix in {".kt", ".java"}
            and any(str(p.resolve()).startswith(str(r) + os.sep) for r in roots)]

def dependencies(test_file, files):
    prod = production_files(files)
    by_name, by_package = {}, {}
    for path in prod:
        by_name.setdefault(path.stem, []).append(path)
        by_package.setdefault(package_of(path), []).append(path)
    source = test_file.read_text(encoding="utf-8")
    queue, uncertain = [], False
    for match in IMPORT_RE.finditer(source):
        name, wildcard = match.group(1), bool(match.group(2))
        if wildcard:
            if not name.startswith("com.maino.evolve"):
                continue
            matches = by_package.get(name.rstrip("."), [])
            if not matches: uncertain = True
            queue.extend(matches)
        else:
            matches = by_name.get(name.rsplit(".", 1)[-1], [])
            exact = [p for p in matches if package_of(p) == name.rpartition(".")[0]]
            if len(exact) == 1: queue.extend(exact)
            elif len(matches) > 0: uncertain = True
    if uncertain: return set(prod)
    resolved = set()
    while queue:
        path = queue.pop()
        if path in resolved: continue
        resolved.add(path)
        # Same-package Kotlin references need no import; include the full package.
        siblings = by_package.get(package_of(path), [])
        resolved.update(siblings)
        queue.extend(siblings)
        for match in IMPORT_RE.finditer(path.read_text(encoding="utf-8")):
            name = match.group(1)
            if match.group(2): queue.extend(by_package.get(name.rstrip("."), []))
            else:
                candidates = by_name.get(name.rsplit(".", 1)[-1], [])
                exact = [p for p in candidates if package_of(p) == name.rpartition(".")[0]]
                if len(exact) == 1: queue.extend(exact)
                elif candidates: return set(prod)
    return resolved if resolved else set(prod)

def units():
    files = tracked_files()
    tests = [p for root in TEST_ROOTS if root.exists() for p in root.rglob("*.kt")]
    output = []
    for path in sorted(tests):
        source = path.read_text(encoding="utf-8")
        package, class_match = package_of(path), CLASS_RE.search(source)
        if not class_match: continue
        class_name = (package + "." if package else "") + class_match.group(1)
        matches = list(TEST_RE.finditer(source))
        methods = [m.group(1) or m.group(2) for m in matches]
        if source.count("@Test") != len(methods):
            raise ValueError(f"Fail-closed test discovery: unmatched @Test annotation in {path}")
        if not methods: continue
        deps = dependencies(path, files)
        inputs = {path, *deps}
        inputs.update(ROOT / item for item in GLOBAL_INPUTS if (ROOT / item).exists())
        for root in (ROOT / "app/src/test/resources", ROOT / "app/src/main/res"):
            if root.exists(): inputs.update(p for p in root.rglob("*") if p.is_file())
        runtime = {"schema": 1, "os": os.environ.get("RUNNER_OS", "Linux"),
                   "java": os.environ.get("JAVA_VERSION", "17"),
                   "gradle": os.environ.get("GRADLE_VERSION", "8.9"),
                   "runner": "junit4-gradle-testDebugUnitTest"}
        for method in methods:
            digest = hashlib.sha256()
            digest.update(json.dumps(runtime, sort_keys=True).encode())
            for item in sorted(inputs, key=lambda p: str(p.relative_to(ROOT))):
                digest.update(str(item.relative_to(ROOT)).encode() + b"\0")
                digest.update(item.read_bytes())
            output.append({"id": class_name + "#" + method, "class": class_name,
                "method": method, "selector": class_name + "." + method,
                "fingerprint": digest.hexdigest(), "dependency_count": len(inputs),
                "dependency_mode": "conservative-package-graph" if deps else "all-source-fallback"})
    return output

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    payload = json.dumps({"schema": 1, "units": units()}, indent=2, sort_keys=True) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(payload, encoding="utf-8")
    print(payload, end="")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
