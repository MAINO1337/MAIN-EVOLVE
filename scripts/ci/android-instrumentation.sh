#!/usr/bin/env bash
# Executed as one Bash process by reactivecircus/android-emulator-runner.
set -euo pipefail
echo "Waiting for emulator connection, Android boot completion, and Package Manager readiness..."
if [ "${ANDROID_I_WANT_MY_TCG:-}" = "yes" ]; then
  echo "Android emulator software CPU emulation fallback: explicitly enabled (TCG)."
else
  echo "::warning::ANDROID_I_WANT_MY_TCG is not enabled; Linux runners without KVM may not boot the x86_64 emulator."
fi
adb start-server || true
adb reconnect offline || true
android_ready=false
boot_completed="unknown"
package_state="unknown"
devices="unknown"
attempt=0
while [ "$attempt" -lt 540 ]; do
  attempt=$((attempt + 1))
  devices="$(adb devices 2>&1 | tr -d '\r' || true)"
  if printf '%s\n' "$devices" | grep -Eq '^emulator-[0-9]+[[:space:]]+device([[:space:]]|$)'; then
    boot_completed="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
    package_state="$(adb shell service check package 2>&1 | tr -d '\r' || true)"
    if [ "$boot_completed" = "1" ] && printf '%s\n' "$package_state" | grep -Fq "Service package: found"; then
      android_ready=true
      break
    fi
  fi
  if [ $((attempt % 10)) -eq 0 ]; then
    adb reconnect offline >/dev/null 2>&1 || true
    adb connect localhost:5555 >/dev/null 2>&1 || true
  fi
  if [ $((attempt % 30)) -eq 0 ]; then
    echo "Emulator readiness attempt $attempt/540; devices=$devices; boot_completed=$boot_completed; package=$package_state"
  fi
  adb start-server >/dev/null 2>&1 || true
  sleep 2
done
if [ "$android_ready" != "true" ]; then
  echo "::error::Android emulator and Package Manager did not become ready within the 18-minute readiness window."
  adb devices -l || true
  adb shell getprop sys.boot_completed || true
  adb shell service check package || true
  adb shell service list | grep -i package || true
  ps -ef | grep -E '[a]db|[e]mulator|[q]emu' || true
  ss -ltnp | grep 5037 || true
  exit 1
fi
adb wait-for-device
api_level="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
case "$api_level" in
  ''|*[!0-9]*)
    echo "::error::Could not determine Android emulator API level: $api_level"
    exit 1
    ;;
esac
if [ "$api_level" -lt 21 ]; then
  echo "::error::Unexpected Android emulator API level: $api_level"
  exit 1
fi
adb shell pm list packages >/dev/null
set +e
gradle --build-cache --no-parallel --max-workers=2 connectedDebugAndroidTest --stacktrace --info
result=$?
set -e
if [ "$result" -ne 0 ]; then
  mkdir -p app/build/reports/androidTests/connected/debug
  adb logcat -d -v threadtime > app/build/reports/androidTests/connected/debug/emulator-logcat.txt || true
  adb shell getprop > app/build/reports/androidTests/connected/debug/emulator-properties.txt || true
  adb shell service list > app/build/reports/androidTests/connected/debug/emulator-services.txt || true
fi
exit "$result"
