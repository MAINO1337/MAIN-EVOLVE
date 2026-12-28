#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:-}"
if [[ -z "$APK_PATH" ]]; then
  mapfile -t apks < <(find app/build/outputs/apk/release -maxdepth 1 -type f -name '*.apk' -print | sort)
  [[ "${#apks[@]}" -eq 1 ]] || { echo "::error::Expected exactly one release APK, found ${#apks[@]}"; exit 1; }
  APK_PATH="${apks[0]}"
fi
[[ -f "$APK_PATH" ]] || { echo "::error::Release APK not found: $APK_PATH"; exit 1; }
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$SDK_ROOT" ]] || { echo "::error::Android SDK root is not set"; exit 1; }
APKANALYZER="$(find "$SDK_ROOT" -type f -path '*/bin/apkanalyzer' -print -quit)"
[[ -x "$APKANALYZER" ]] || { echo "::error::apkanalyzer was not found"; exit 1; }

SIZE_BYTES="$(stat -c '%s' "$APK_PATH")"
MAX_BYTES="$((100 * 1024 * 1024))"
(( SIZE_BYTES <= MAX_BYTES )) || { echo "::error::Release APK exceeds 100 MiB: $SIZE_BYTES bytes"; exit 1; }
"$APKANALYZER" apk summary "$APK_PATH"
"$APKANALYZER" manifest permissions "$APK_PATH" > manifest-permissions.txt
"$APKANALYZER" manifest print "$APK_PATH" > manifest.xml
"$APKANALYZER" files list "$APK_PATH" > apk-files.txt

python3 - "$APK_PATH" manifest.xml <<'PY'
import struct, sys, zipfile
import xml.etree.ElementTree as ET
apk_path, manifest_path = sys.argv[1:3]
a = "{http://schemas.android.com/apk/res/android}"
root = ET.parse(manifest_path).getroot()
app = root.find("application")
if app is None:
    raise SystemExit("APK manifest has no application element")
permissions = {p.get(a + "name") for p in root.findall("uses-permission")}
required = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_WIFI_STATE",
    "android.permission.WAKE_LOCK",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
}
missing = sorted(required - permissions)
if missing:
    raise SystemExit("Missing APK permissions: " + ", ".join(missing))
services = app.findall("service")
def has_special_use(value):
    if "specialUse" in value:
        return True
    try:
        return bool(int(value, 0) & 0x40000000)
    except ValueError:
        return False

if not any(has_special_use(s.get(a + "foregroundServiceType") or "") for s in services):
    raise SystemExit("No service declares foregroundServiceType=specialUse (0x40000000)")
access = [s for s in services if s.get(a + "permission") == "android.permission.BIND_ACCESSIBILITY_SERVICE"]
if not access:
    raise SystemExit("Accessibility service lacks BIND_ACCESSIBILITY_SERVICE")
if not any(s.get(a + "exported") == "true" and any(
    act.get(a + "name") == "android.accessibilityservice.AccessibilityService"
    for intent in s.findall("intent-filter") for act in intent.findall("action")
) for s in access):
    raise SystemExit("Accessibility service is not explicitly system-bindable")
if not any(meta.get(a + "name") == "android.accessibilityservice" and meta.get(a + "resource")
           for s in access for meta in s.findall("meta-data")):
    raise SystemExit("Accessibility service XML metadata missing")
for receiver in app.findall("receiver"):
    if receiver.get(a + "exported") not in ("true", "false"):
        raise SystemExit("Receiver lacks explicit android:exported: " + str(receiver.get(a + "name")))
if not any((p.get(a + "name") or "").endswith("ShizukuProvider") and
           (p.get(a + "authorities") or "").endswith(".shizuku") for p in app.findall("provider")):
    raise SystemExit("Shizuku provider missing")
with zipfile.ZipFile(apk_path) as z:
    libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
    if libs:
        arm64 = [n for n in libs if n.startswith("lib/arm64-v8a/")]
        if not arm64:
            raise SystemExit("Native libraries exist but arm64-v8a is absent")
        for name in arm64:
            data = z.read(name)
            if len(data) < 20 or data[:4] != b"\x7fELF" or data[4] != 2 or data[5] not in (1, 2):
                raise SystemExit("Invalid 64-bit ELF: " + name)
            machine = struct.unpack("<H" if data[5] == 1 else ">H", data[18:20])[0]
            if machine != 183:
                raise SystemExit("Non-AArch64 library in arm64-v8a: " + name)
        print("Verified", len(arm64), "AArch64 shared libraries.")
    else:
        print("No native shared libraries are packaged; ABI inspection is not applicable.")
print("Manifest, permissions, exported receivers, AccessibilityService, Shizuku provider and APK size passed.")
PY
echo "Release APK: $APK_PATH"
echo "Release APK size: $SIZE_BYTES bytes"
