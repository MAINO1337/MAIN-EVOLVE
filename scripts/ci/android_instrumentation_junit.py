#!/usr/bin/env python3
"""Convert successful direct AndroidJUnitRunner probes into auditable JUnit XML."""
from __future__ import annotations

import argparse
import re
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PROBES = {
    "grant": (
        "com.maino.evolve.network.ShizukuRuntimeInstrumentedTest",
        "officialManagerGrantIsObservedAgainstTheLiveBinder",
    ),
    "revocation": (
        "com.maino.evolve.network.ShizukuRevocationPostCheckTest",
        "actualManagerRevocationFallsBackAfterFreshProcessRestart",
    ),
}


def parse_probe(path: Path, expected: tuple[str, str]) -> tuple[str, str, float]:
    if not path.is_file():
        raise ValueError(f"Direct instrumentation output is missing: {path}")
    pending: dict[str, str] = {}
    completed: list[tuple[str, str, int, float]] = []
    started_at: dict[tuple[str, str], float] = {}
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        status = re.match(r"^INSTRUMENTATION_STATUS: ([^=]+)=(.*)$", line)
        if status:
            pending[status.group(1).strip()] = status.group(2).strip()
            continue
        code = re.match(r"^INSTRUMENTATION_STATUS_CODE: (-?\d+)$", line)
        if not code:
            continue
        classname = pending.get("class", "")
        method = pending.get("test", "")
        if classname and method:
            key = (classname, method)
            now = time.monotonic()
            if int(code.group(1)) == 1:
                started_at[key] = now
            elif int(code.group(1)) in (0, -1, -2, -3):
                elapsed = max(0.0, now - started_at.get(key, now))
                completed.append((classname, method, int(code.group(1)), elapsed))
        pending = {}

    matches = [row for row in completed if row[:2] == expected]
    if len(matches) != 1:
        raise ValueError(
            f"Expected exactly one completed instrumentation result for "
            f"{expected[0]}#{expected[1]}, observed={matches}"
        )
    classname, method, result_code, elapsed = matches[0]
    if result_code != 0:
        raise ValueError(
            f"Instrumentation did not report success for {classname}#{method}; "
            f"status_code={result_code}"
        )
    return classname, method, elapsed


def remove_duplicate_case(root: Path, classname: str, method: str) -> None:
    for report in sorted(root.rglob("TEST-*.xml")):
        try:
            document = ET.parse(report)
        except (ET.ParseError, OSError):
            continue
        tree = document.getroot()
        parents = {child: parent for parent in tree.iter() for child in parent}
        changed = False
        for case in list(tree.iter("testcase")):
            if case.attrib.get("classname") == classname and case.attrib.get("name") == method:
                parent = parents.get(case)
                if parent is not None:
                    parent.remove(case)
                    changed = True
        if not changed:
            continue
        for suite in ([tree] if tree.tag == "testsuite" else list(tree.iter("testsuite"))):
            cases = list(suite.findall("testcase"))
            suite.set("tests", str(len(cases)))
            suite.set("failures", str(sum(case.find("failure") is not None for case in cases)))
            suite.set("errors", str(sum(case.find("error") is not None for case in cases)))
            suite.set("skipped", str(sum(case.find("skipped") is not None for case in cases)))
            suite.set("time", f"{sum(float(case.attrib.get('time', '0') or 0) for case in cases):.3f}")
        if tree.tag == "testsuites":
            suites = list(tree.iter("testsuite"))
            for key in ("tests", "failures", "errors", "skipped"):
                tree.set(key, str(sum(int(suite.attrib.get(key, "0")) for suite in suites)))
            tree.set("time", f"{sum(float(suite.attrib.get('time', '0') or 0) for suite in suites):.3f}")
        document.write(report, encoding="utf-8", xml_declaration=True)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--junit-root", required=True, type=Path)
    parser.add_argument("--grant-output", required=True, type=Path)
    parser.add_argument("--revocation-output", required=True, type=Path)
    args = parser.parse_args()
    try:
        grant = parse_probe(args.grant_output, PROBES["grant"])
        revoked = parse_probe(args.revocation_output, PROBES["revocation"])
        args.junit_root.mkdir(parents=True, exist_ok=True)
        # The initial Gradle suite also ran the grant test before its target APK
        # was removed. Replace that earlier case with the post-reinstall execution.
        remove_duplicate_case(args.junit_root, *PROBES["grant"])
        suite = ET.Element("testsuite", {
            "name": "MAINO EVOLVE direct Shizuku authorization probes",
            "tests": "2", "failures": "0", "errors": "0", "skipped": "0",
            "time": f"{grant[2] + revoked[2]:.3f}",
        })
        for classname, method, elapsed in (grant, revoked):
            ET.SubElement(suite, "testcase", {
                "classname": classname, "name": method, "time": f"{elapsed:.3f}",
            })
        output = args.junit_root / "TEST-maino-shizuku-direct-probes.xml"
        ET.ElementTree(suite).write(output, encoding="utf-8", xml_declaration=True)
        print(
            "SHIZUKU_JUNIT_EVIDENCE_RECORDED "
            f"grant={grant[0]}#{grant[1]} "
            f"revocation={revoked[0]}#{revoked[1]} output={output}"
        )
        return 0
    except (OSError, ValueError, ET.ParseError) as exc:
        print(f"::error::Could not reconcile direct Shizuku instrumentation into JUnit evidence: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
