#!/usr/bin/env python3
"""Create exact-runtime Android instrumentation evidence for the MAINO EVOLVE AVL."""
from __future__ import annotations
import argparse
import json
import os
import sys
from pathlib import Path

from avl_consolidate import build_android_evidence, digest_json, load_inventory


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--inventory", required=True)
    parser.add_argument("--junit-root", required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--pr-head-sha", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--run-attempt", required=True)
    parser.add_argument("--scope", required=True)
    parser.add_argument("--api-level", default="34")
    parser.add_argument("--abi", default="x86_64")
    parser.add_argument("--target", default="default")
    parser.add_argument("--package", default="")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    try:
        inventory = load_inventory(args.inventory)
        env = dict(os.environ)
        env.update({
            "ANDROID_API_LEVEL": args.api_level,
            "ANDROID_ABI": args.abi,
            "ANDROID_TARGET": args.target,
            "INSTRUMENTATION_PACKAGE": args.package,
        })
        manifest = build_android_evidence(
            inventory, args.junit_root, args.source_sha, args.run_id,
            args.run_attempt, args.scope, env
        )
        manifest["pr_head_sha"] = args.pr_head_sha
        manifest.pop("integrity_sha256", None)
        manifest["integrity_sha256"] = digest_json(manifest)
        summary = manifest["junit_summary"]
        if not summary["tests"]:
            raise ValueError("Android JUnit XML is missing; no TESTED evidence can be emitted")
        if summary["failures"] or summary["errors"] or summary["skipped"]:
            raise ValueError("Android JUnit contains failures, errors, or skipped tests")
        expected = {
            x["id"] for x in inventory["units"]
            if x.get("kind") == "test-method" and "/src/androidTest/" in x.get("path", "")
        }
        observed = {x["unit_id"] for x in manifest["unit_states"]}
        if expected != observed:
            raise ValueError(f"Android test inventory mismatch: expected {len(expected)} methods, found {len(observed)}")
        selected_ids = {
            x["id"] for x in inventory["units"]
            if x.get("kind") == "test-method" and "/src/androidTest/" in x.get("path", "")
            and (not args.package or x.get("name", "").startswith(args.package + "."))
        }
        selected_states = [x for x in manifest["unit_states"] if x["unit_id"] in selected_ids]
        if len(selected_states) != len(selected_ids) or any(x["verification_state"] != "TESTED" for x in selected_states):
            raise ValueError("At least one selected Android test method is not successfully verified")
        Path(args.output).parent.mkdir(parents=True, exist_ok=True)
        Path(args.output).write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(json.dumps({
            "status": "TESTED",
            "source_sha": args.source_sha,
            "pr_head_sha": args.pr_head_sha,
            "run_id": int(args.run_id),
            "tests": summary["tests"],
            "classes": summary["classes"],
            "records": len(manifest["records"]),
            "runtime_sha256": manifest["records"][0]["runtime_sha256"] if manifest["records"] else None,
            "command_sha256": manifest["records"][0]["command_sha256"] if manifest["records"] else None,
            "output": args.output,
        }, indent=2, sort_keys=True))
    except (OSError, ValueError, KeyError, TypeError, json.JSONDecodeError) as exc:
        print(f"Android AVL evidence rejected: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
