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
gradle_args=(--build-cache --parallel --max-workers=2 connectedDebugAndroidTest --stacktrace --console=plain)
if [ -n "${INSTRUMENTATION_PACKAGE:-}" ]; then
  echo "Running targeted instrumentation package: ${INSTRUMENTATION_PACKAGE}"
  gradle_args+=("-Pandroid.testInstrumentationRunnerArguments.package=${INSTRUMENTATION_PACKAGE}")
else
  echo "Running the complete Android instrumentation suite."
fi
gradle "${gradle_args[@]}"
result=$?
set -e

# Retry only classes reported as failed, on the already-booted emulator.
# Emulator/compile/setup failures without JUnit class reports remain hard failures.
if [ "$result" -ne 0 ]; then
  mapfile -t failed_classes < <(python3 - <<'PY'
import pathlib
import xml.etree.ElementTree as ET

roots = [
    pathlib.Path("app/build/outputs/androidTest-results"),
    pathlib.Path("app/build/reports/androidTests"),
]
failed = set()
for root in roots:
    if not root.exists():
        continue
    for report in root.rglob("*.xml"):
        try:
            tree = ET.parse(report)
        except (ET.ParseError, OSError):
            continue
        for case in tree.iter("testcase"):
            if case.find("failure") is not None or case.find("error") is not None:
                name = case.attrib.get("classname", "").strip()
                if name:
                    failed.add(name)
for name in sorted(failed):
    print(name)
PY
  )

  if [ "${#failed_classes[@]}" -gt 0 ]; then
    echo "::warning::Initial instrumentation run failed; retrying ${#failed_classes[@]} failed test class(es) without rebooting the emulator."
    retry_failed=0
    for test_class in "${failed_classes[@]}"; do
      echo "::group::Targeted instrumentation retry: $test_class"
      adb shell pm clear com.maino.evolve >/dev/null 2>&1 || true
      set +e
      gradle --build-cache --parallel --max-workers=2 connectedDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
        --stacktrace --console=plain
      retry_result=$?
      set -e
      echo "::endgroup::"
      if [ "$retry_result" -ne 0 ]; then
        retry_failed=1
      fi
    done
    if [ "$retry_failed" -eq 0 ]; then
      echo "::warning::All initially failing instrumentation classes passed their targeted retry, but the original instrumentation verdict remains failed. Treat this as a flaky test and repair the underlying race instead of recording a false green."
      # Keep the first full-suite failure authoritative, matching JVM JUnit
      # replay policy. Targeted retries are diagnostic evidence only.
    else
      echo "::error::At least one targeted instrumentation retry still failed; original failure remains authoritative."
    fi
  else
    echo "::error::Instrumentation failed without class-level JUnit failure reports; treating this as an infrastructure or setup failure."
  fi
fi

if [ "$result" -ne 0 ]; then
  mkdir -p app/build/reports/androidTests/connected/debug
  adb logcat -d -v threadtime > app/build/reports/androidTests/connected/debug/emulator-logcat.txt || true
  adb shell getprop > app/build/reports/androidTests/connected/debug/emulator-properties.txt || true
  adb shell service list > app/build/reports/androidTests/connected/debug/emulator-services.txt || true
fi
exit "$result"
