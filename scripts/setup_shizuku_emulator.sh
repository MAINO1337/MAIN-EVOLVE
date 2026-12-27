#!/usr/bin/env bash
# Install and start the official Shizuku server in ADB mode on an ephemeral CI emulator.
# This script deliberately does NOT grant Shizuku API permission to the application.
set -euo pipefail

readonly SHIZUKU_PACKAGE="moe.shizuku.privileged.api"
readonly RELEASE_API="https://api.github.com/repos/RikkaApps/Shizuku/releases/latest"
readonly WORK_DIR="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/maino-shizuku"
mkdir -p "$WORK_DIR"
readonly APK="$WORK_DIR/shizuku.apk"

command -v adb >/dev/null || { echo "::error::adb is required"; exit 1; }
command -v curl >/dev/null || { echo "::error::curl is required"; exit 1; }
command -v python3 >/dev/null || { echo "::error::python3 is required"; exit 1; }

echo "Resolving the latest official RikkaApps/Shizuku release..."
release_json="$(curl --fail --silent --show-error --location \
  -H 'Accept: application/vnd.github+json' "$RELEASE_API")"
asset_url="$(python3 -c '
import json, sys
release = json.load(sys.stdin)
assets = [a for a in release.get("assets", []) if a.get("name", "").endswith("-release.apk")]
if len(assets) != 1:
    raise SystemExit("Expected exactly one official Shizuku release APK asset")
url = assets[0].get("browser_download_url", "")
if not url.startswith("https://github.com/RikkaApps/Shizuku/releases/download/"):
    raise SystemExit("Release APK URL is not from the official Shizuku repository")
print(url)
' <<< "$release_json")"
release_tag="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["tag_name"])' <<< "$release_json")"

echo "Downloading official Shizuku $release_tag..."
curl --fail --silent --show-error --location "$asset_url" --output "$APK"
test -s "$APK"
sha256sum "$APK"

if command -v apkanalyzer >/dev/null 2>&1; then
  actual_package="$(apkanalyzer manifest application-id "$APK")"
elif command -v aapt >/dev/null 2>&1; then
  actual_package="$(aapt dump badging "$APK" | sed -n "s/^package: name='\\([^']*\\)'.*/\\1/p" | head -n1)"
else
  echo "::error::apkanalyzer or aapt is required to verify the downloaded APK package id."
  exit 1
fi
if [[ "$actual_package" != "$SHIZUKU_PACKAGE" ]]; then
  echo "::error::Unexpected Shizuku APK package id: $actual_package"
  exit 1
fi

adb wait-for-device
adb install -r "$APK"
adb shell pm path "$SHIZUKU_PACKAGE" >/dev/null
adb shell monkey -p "$SHIZUKU_PACKAGE" -c android.intent.category.LAUNCHER 1 >/dev/null
start_script="/sdcard/Android/data/$SHIZUKU_PACKAGE/start.sh"

echo "Waiting for Shizuku manager to extract its official ADB startup script..."
for attempt in $(seq 1 30); do
  if adb shell test -s "$start_script" >/dev/null 2>&1; then
    break
  fi
  sleep 1
done
if ! adb shell test -s "$start_script" >/dev/null 2>&1; then
  echo "::error::Official Shizuku start.sh was not extracted at $start_script"
  adb logcat -d -s Shizuku:* AndroidRuntime:E || true
  exit 1
fi

echo "Starting the official Shizuku server using the emulator's ADB shell identity..."
adb shell sh "$start_script"
server_ready=false
for attempt in $(seq 1 30); do
  process_list="$(adb shell ps -A 2>/dev/null | tr -d '\r' || true)"
  if printf '%s\n' "$process_list" | grep -Eiq '[s]hizuku(_server)?'; then
    server_ready=true
    break
  fi
  sleep 1
done
if [[ "$server_ready" != "true" ]]; then
  echo "::error::Shizuku server process did not appear after official start.sh execution."
  adb shell ps -A || true
  adb logcat -d -s Shizuku:* AndroidRuntime:E || true
  exit 1
fi

echo "Shizuku $release_tag server process is running."
echo "Security boundary: no app permission was granted; instrumentation must verify Binder reachability and denied-access fallback."
printf '%s\n' "SHIZUKU_RELEASE=$release_tag" "SHIZUKU_PACKAGE=$SHIZUKU_PACKAGE" >> "${GITHUB_ENV:-/dev/null}" 2>/dev/null || true
