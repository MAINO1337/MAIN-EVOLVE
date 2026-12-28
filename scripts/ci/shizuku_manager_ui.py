#!/usr/bin/env python3
"""Drive official Shizuku Manager UI from host ADB; never mutate permission via pm."""
from __future__ import annotations
import argparse, pathlib, re, subprocess, sys, time
import xml.etree.ElementTree as ET

MANAGER_PACKAGE = "moe.shizuku.privileged.api"
DEFAULT_APP_PACKAGE = "com.maino.evolve"
MANAGE_APPS_LABEL = "Tap to manage authorized apps"
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def _bounds_center(bounds: str):
    match = BOUNDS_RE.fullmatch(bounds.strip())
    if not match:
        return None
    left, top, right, bottom = map(int, match.groups())
    return ((left + right) // 2, (top + bottom) // 2) if right > left and bottom > top else None


def find_click_point(xml_text: str, target: str):
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return None

    def visit(node, ancestors):
        text, desc = node.attrib.get("text", "").strip(), node.attrib.get("content-desc", "").strip()
        if node.attrib.get("visible-to-user", "true") != "false" and (text == target or desc == target):
            for candidate in reversed([*ancestors, node]):
                if candidate.attrib.get("clickable", "false") == "true":
                    point = _bounds_center(candidate.attrib.get("bounds", ""))
                    if point:
                        return point
            return _bounds_center(node.attrib.get("bounds", ""))
        for child in list(node):
            found = visit(child, [*ancestors, node])
            if found:
                return found
        return None
    return visit(root, [])


def find_package_switch_state(xml_text: str, package: str):
    """Return the official Manager switch state for one exact package row."""
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return None

    def visit(node):
        descendants = list(node.iter())
        if any(
            item.attrib.get("text", "").strip() == package
            or item.attrib.get("content-desc", "").strip() == package
            for item in descendants
        ):
            switches = [
                item for item in descendants
                if item.attrib.get("class") == "android.widget.Switch"
            ]
            if len(switches) == 1:
                checked = switches[0].attrib.get("checked", "").strip().lower()
                if checked in ("true", "false"):
                    return checked == "true"
        for child in list(node):
            found = visit(child)
            if found is not None:
                return found
        return None

    return visit(root)


def _adb(*args, timeout=20, check=True):
    result = subprocess.run(["adb", *args], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout, check=False)
    if check and result.returncode:
        raise RuntimeError(f"adb {' '.join(args)} failed ({result.returncode}): {result.stdout.strip()}")
    return result.stdout


class ManagerUi:
    def __init__(self, package, diagnostics, timeout=45.0):
        self.package, self.diagnostics, self.timeout = package, diagnostics, timeout
        diagnostics.mkdir(parents=True, exist_ok=True)
        self.index = 0

    def snapshot(self, label):
        remote = "/sdcard/maino-shizuku-window.xml"
        _adb("shell", "rm", "-f", remote, check=False)
        dump_output = _adb("shell", "uiautomator", "dump", "--compressed", remote, timeout=30, check=False)
        if "dumped" not in dump_output.lower():
            raise RuntimeError(f"uiautomator dump failed: {dump_output.strip()}")
        content = _adb("exec-out", "cat", remote, timeout=15, check=False)
        self.index += 1
        safe = re.sub(r"[^a-zA-Z0-9_.-]+", "_", label)
        (self.diagnostics / f"ui-{self.index:02d}-{safe}.xml").write_text(content, encoding="utf-8")
        if "<hierarchy" not in content:
            raise RuntimeError(f"Invalid UI hierarchy: {content[-500:]}")
        return content

    def swipe(self):
        size = _adb("shell", "wm", "size", check=False)
        match = re.search(r"(?:Physical|Override) size:\s*(\d+)x(\d+)", size)
        width, height = map(int, match.groups()) if match else (1080, 1920)
        x = width // 2
        _adb("shell", "input", "swipe", str(x), str(int(height*.82)), str(x), str(int(height*.36)), "250", check=False)

    def wait_text(self, target, label):
        deadline, last = time.monotonic()+self.timeout, ""
        while time.monotonic() < deadline:
            last = self.snapshot(label)
            try:
                root = ET.fromstring(last)
            except ET.ParseError:
                root = None
            if root is not None and any(n.attrib.get("visible-to-user", "true") != "false" and (n.attrib.get("text", "").strip() == target or n.attrib.get("content-desc", "").strip() == target) for n in root.iter()):
                return
            self.swipe()
            time.sleep(1)
        raise RuntimeError(f"Timed out waiting for exact UI label {target!r}: {last[-1200:]}")

    def tap_text(self, target, label):
        deadline, last = time.monotonic()+self.timeout, ""
        while time.monotonic() < deadline:
            last = self.snapshot(label)
            point = find_click_point(last, target)
            if point:
                x, y = point
                _adb("shell", "input", "tap", str(x), str(y))
                print(f"SHIZUKU_MANAGER_UI_TAP label={target!r} x={x} y={y}", flush=True)
                time.sleep(1)
                return
            self.swipe()
            time.sleep(1)
        raise RuntimeError(f"Timed out finding clickable UI label {target!r}: {last[-1200:]}")

    def perform(self, action):
        _adb("shell", "am", "force-stop", MANAGER_PACKAGE)
        _adb("shell", "monkey", "-p", MANAGER_PACKAGE, "-c", "android.intent.category.LAUNCHER", "1")
        self.wait_text(MANAGE_APPS_LABEL, f"{action}-manager-home")
        self.tap_text(MANAGE_APPS_LABEL, f"{action}-open-app-list")
        self.wait_text(self.package, f"{action}-app-list")
        self.tap_text(self.package, f"{action}-tap-package")
        final_snapshot = self.snapshot(f"{action}-after-package-tap")
        switch_state = find_package_switch_state(final_snapshot, self.package)
        expected_state = action == "regrant"
        if switch_state is None:
            raise RuntimeError(f"Manager did not expose an exact permission switch for {self.package}")
        if switch_state != expected_state:
            expected = "granted" if expected_state else "revoked"
            actual = "granted" if switch_state else "revoked"
            raise RuntimeError(f"Manager switch did not reach {expected} state for {self.package}; actual={actual}")
        print(f"SHIZUKU_MANAGER_UI_ACTION action={action} package={self.package} switch={'granted' if switch_state else 'revoked'}", flush=True)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=("revoke", "regrant"))
    parser.add_argument("--package", default=DEFAULT_APP_PACKAGE)
    parser.add_argument("--diagnostics", required=True, type=pathlib.Path)
    args = parser.parse_args()
    try:
        ManagerUi(args.package, args.diagnostics).perform(args.action)
    except Exception as exc:
        print(f"::error::Shizuku Manager UI {args.action} failed: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
