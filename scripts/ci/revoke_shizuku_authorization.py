#!/usr/bin/env python3
"""Revoke MAINO EVOLVE's Shizuku grant from the host side, outside its app process."""
from __future__ import annotations

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

MANAGER_PACKAGE = "moe.shizuku.privileged.api"
TARGET_PACKAGE = "com.maino.evolve"
SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23"
WINDOW_PATH = "/sdcard/maino-evolve-window.xml"
TIMEOUT_SECONDS = 20

NAVIGATION_LABELS = (
    "Authorized applications",
    "Authorized apps",
    "Manage applications",
    "Manage apps",
    "Applications",
    "Apps",
)
TARGET_LABELS = ("MAINO EVOLVE", TARGET_PACKAGE)


def adb(*args: str, timeout: int = 15) -> str:
    result = subprocess.run(
        ["adb", *args], text=True, capture_output=True, timeout=timeout, check=False
    )
    if result.returncode:
        raise RuntimeError(
            f"adb {' '.join(args)} failed ({result.returncode}): "
            f"{(result.stderr or result.stdout).strip()}"
        )
    return result.stdout.strip()


def permission_state() -> bool:
    # PackageManager's check-permission command reports both states explicitly.
    # dumpsys package may omit a revoked runtime permission entirely, which is
    # indistinguishable from an unknown permission if we only scan its text.
    output = adb(
        "shell", "pm", "check-permission", SHIZUKU_PERMISSION, TARGET_PACKAGE,
        timeout=20,
    ).strip().lower()
    if output == "granted":
        return True
    if output == "denied":
        return False
    raise RuntimeError(
        "Package Manager returned an unrecognized permission state for "
        f"{SHIZUKU_PERMISSION} on {TARGET_PACKAGE}: {output!r}"
    )


def wait_permission(expected: bool, timeout: int = TIMEOUT_SECONDS) -> None:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if permission_state() is expected:
            return
        time.sleep(0.4)
    raise RuntimeError(
        f"Package Manager did not report {SHIZUKU_PERMISSION} granted={str(expected).lower()} "
        f"for {TARGET_PACKAGE}; observed={permission_state()}"
    )


def dump_hierarchy() -> tuple[ET.Element, dict[ET.Element, ET.Element]]:
    adb("shell", "uiautomator", "dump", WINDOW_PATH, timeout=25)
    raw = adb("shell", "cat", WINDOW_PATH, timeout=10)
    root = ET.fromstring(raw)
    parents = {child: parent for parent in root.iter() for child in parent}
    return root, parents


def node_label(node: ET.Element) -> str:
    return (node.attrib.get("text") or node.attrib.get("content-desc") or "").strip()


def click_label(labels: tuple[str, ...], description: str, timeout: int = TIMEOUT_SECONDS) -> str:
    deadline = time.monotonic() + timeout
    wanted = tuple(label.casefold() for label in labels)
    while time.monotonic() < deadline:
        root, parents = dump_hierarchy()
        candidates = []
        for node in root.iter():
            label = node_label(node)
            if not label:
                continue
            normalized = label.casefold()
            if any(normalized == item or item in normalized for item in wanted):
                candidates.append(node)
        for node in candidates:
            clickable = node
            while clickable is not None and clickable.attrib.get("clickable") != "true":
                clickable = parents.get(clickable)
            target = clickable or node
            bounds = target.attrib.get("bounds", "")
            match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
            if not match:
                continue
            x1, y1, x2, y2 = map(int, match.groups())
            adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(1.0)
            print(f"Tapped {description}: {node_label(node)}")
            return node_label(node)
        time.sleep(0.5)
    raise RuntimeError(
        f"Could not locate {description}. Visible labels: "
        + ", ".join(node_label(n) for n in root.iter() if node_label(n))[:1800]
    )


def main() -> int:
    try:
        adb("wait-for-device", timeout=30)
        if not adb("shell", "pm", "path", TARGET_PACKAGE):
            raise RuntimeError(f"{TARGET_PACKAGE} is not installed")
        if not adb("shell", "pm", "path", MANAGER_PACKAGE):
            raise RuntimeError("Official Shizuku Manager is not installed")

        wait_permission(True)
        processes = adb("shell", "ps", "-A")
        if "shizuku_server" not in processes.lower():
            raise RuntimeError("Shizuku server is not running before revocation")

        adb("shell", "monkey", "-p", MANAGER_PACKAGE, "-c", "android.intent.category.LAUNCHER", "1")
        time.sleep(2.0)
        click_label(NAVIGATION_LABELS, "Shizuku authorization list")
        click_label(TARGET_LABELS, "MAINO EVOLVE authorization row")
        wait_permission(False)

        processes_after = adb("shell", "ps", "-A")
        if "shizuku_server" not in processes_after.lower():
            raise RuntimeError("Shizuku Binder server process died during app authorization revocation")

        print(
            "SHIZUKU_REVOCATION_VERIFIED "
            f"package={TARGET_PACKAGE} permission={SHIZUKU_PERMISSION} "
            "before=true after=false binder_server=alive"
        )
        return 0
    except (OSError, subprocess.SubprocessError, ET.ParseError, RuntimeError) as exc:
        print(f"::error::Shizuku host-side revocation failed: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
