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
if [ "$api_level" -ne 34 ]; then
  echo "::error::Live Shizuku verification requires the configured Android 14 (API 34) emulator; found API $api_level."
  exit 1
fi
# Start the official Shizuku server in ADB mode. The setup script never grants
# API_V23 permission; instrumentation verifies the live Binder and denied fallback.
bash scripts/setup_shizuku_emulator.sh
adb shell ps -A | grep -Eiq "[s]hizuku(_server)?" || {
  echo "::error::Shizuku server process disappeared before instrumentation."
  exit 1
}
adb shell pm list packages >/dev/null
set +e
gradle_args=(--build-cache --parallel --max-workers=2 connectedDebugAndroidTest --stacktrace --console=plain)
gradle_args+=("-Pandroid.testInstrumentationRunnerArguments.notClass=com.maino.evolve.network.ShizukuRevocationPostCheckTest")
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
      case "$test_class" in
        com.maino.evolve.network.ShizukuRuntimeInstrumentedTest)
          echo "::warning::Not retrying $test_class: it changes persistent Shizuku Manager authorization state; rerunning on the same emulator would not be an independent attempt."
          retry_failed=1
          continue
          ;;
      esac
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
      echo "::notice::All initially failing instrumentation classes passed their targeted retry."
      result=0
    else
      echo "::error::At least one targeted instrumentation retry still failed."
      result=1
    fi
  else
    echo "::error::Instrumentation failed without class-level JUnit failure reports; treating this as an infrastructure or setup failure."
  fi
fi

# Revocation force-stops the target package. Keep the revocation controller outside
# that process: grant in the first instrumentation pass, revoke from the host via
# the official Manager UI, then start a fresh instrumentation process for fallback.
if [ "$result" -eq 0 ] && [ -z "${INSTRUMENTATION_PACKAGE:-}" ]; then
  # Android Gradle Plugin's connected test runner removes the target APK after
  # instrumentation. Reinstall the exact debug APK before the host-side Manager
  # revocation so the Manager can resolve the same package and its saved grant.
  app_apk="app/build/outputs/apk/debug/app-debug.apk"
  if [[ ! -s "$app_apk" ]]; then
    echo "::error::Expected debug APK is missing after connected instrumentation: $app_apk"
    result=1
  elif ! adb install -r "$app_apk"; then
    echo "::error::Could not reinstall MAINO EVOLVE after Gradle instrumentation cleanup."
    result=1
  elif ! adb shell pm path com.maino.evolve >/dev/null; then
    echo "::error::MAINO EVOLVE package is still unavailable after APK reinstall."
    result=1
  fi
fi

if [ "$result" -eq 0 ] && [ -z "${INSTRUMENTATION_PACKAGE:-}" ]; then
  android_results="app/build/outputs/androidTest-results/connected/debug"
  probe_results="app/build/reports/androidTests/connected/debug"
  test_apk="app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
  mkdir -p "$probe_results"

  # connectedDebugAndroidTest uninstalls the target app after the first suite.
  # Reinstalling it resets the Shizuku API_V23 grant, so obtain a fresh grant
  # through the real Shizuku Manager confirmation UI using the installed test APK
  # and Android's instrumentation runner directly (not another UTP/Gradle task).
  if [[ ! -s "$test_apk" ]]; then
    echo "::error::Expected Android test APK is missing: $test_apk"
    result=1
  elif ! adb install -r "$test_apk"; then
    echo "::error::Could not install the Android instrumentation APK for the post-install grant probe."
    result=1
  fi

  instrumentation_component=""
  if [ "$result" -eq 0 ]; then
    instrumentation_component="$(adb shell pm list instrumentation | tr -d '\r' | sed -n 's/^instrumentation:\([^ ]*\) (target=com.maino.evolve)$/\1/p' | head -n 1)"
    if [ -z "$instrumentation_component" ]; then
      echo "::error::Could not resolve MAINO EVOLVE's installed AndroidJUnitRunner component."
      adb shell pm list instrumentation || true
      result=1
    fi
  fi

  run_shizuku_probe() {
    local test_selector="$1"
    local label="$2"
    local output_file="$3"
    local probe_status=0
    echo "Running direct Android instrumentation probe: $label"
    set +e
    # Raw mode preserves exact class/method/status records for strict JUnit
    # reconciliation; human-readable mode only prints a class-level dot summary.
    adb shell am instrument -w -r -e class "$test_selector" "$instrumentation_component" 2>&1 | tee "$output_file"
    probe_status=${PIPESTATUS[0]}
    set -e
    expected_class="${test_selector%%#*}"
    expected_method="${test_selector##*#}"
    if [ "$probe_status" -ne 0 ] \
      || ! grep -Fqx "INSTRUMENTATION_STATUS: class=$expected_class" "$output_file" \
      || ! grep -Fqx "INSTRUMENTATION_STATUS: test=$expected_method" "$output_file" \
      || ! grep -Fqx "INSTRUMENTATION_STATUS_CODE: 0" "$output_file" \
      || ! grep -Fqx "INSTRUMENTATION_CODE: -1" "$output_file"; then
      echo "::error::Android instrumentation probe did not report one exact successful raw JUnit result: $label (exit=$probe_status)."
      return 1
    fi
    echo "SHIZUKU_INSTRUMENTATION_PROBE_PASSED label=$label selector=$test_selector"
  }

  if [ "$result" -eq 0 ]; then
    run_shizuku_probe \
      "com.maino.evolve.network.ShizukuRuntimeInstrumentedTest#officialManagerGrantIsObservedAgainstTheLiveBinder" \
      "post-install official Manager grant" \
      "$probe_results/shizuku-post-install-grant.txt" || result=1
  fi
fi

if [ "$result" -eq 0 ] && [ -z "${INSTRUMENTATION_PACKAGE:-}" ]; then
  echo "Running host-side official Shizuku Manager authorization revocation..."
  if ! python3 scripts/ci/revoke_shizuku_authorization.py; then
    result=1
  else
    run_shizuku_probe \
      "com.maino.evolve.network.ShizukuRevocationPostCheckTest#actualManagerRevocationFallsBackAfterFreshProcessRestart" \
      "fresh-process post-revocation fallback" \
      "$probe_results/shizuku-post-revocation-fallback.txt" || result=1
    if [ "$result" -eq 0 ]; then
      python3 scripts/ci/android_instrumentation_junit.py \
        --junit-root "$android_results" \
        --grant-output "$probe_results/shizuku-post-install-grant.txt" \
        --revocation-output "$probe_results/shizuku-post-revocation-fallback.txt" || result=1
    fi
    if [ "$result" -eq 0 ]; then
      echo "Shizuku post-install grant, official host-side revocation, fresh-process fallback, and JUnit evidence reconciliation passed."
    fi
  fi
fi

if [ "$result" -ne 0 ]; then
  mkdir -p app/build/reports/androidTests/connected/debug
  adb logcat -d -v threadtime > app/build/reports/androidTests/connected/debug/emulator-logcat.txt || true
  adb shell getprop > app/build/reports/androidTests/connected/debug/emulator-properties.txt || true
  adb shell service list > app/build/reports/androidTests/connected/debug/emulator-services.txt || true
else
  echo "Generating Android AVL evidence while the exact API 34 emulator is still online..."
  mkdir -p app/build/ci-diagnostics
  python3 scripts/ci/application_verification_ledger.py \
    --output app/build/ci-diagnostics/application-verification-ledger.json \
    --plan-output app/build/ci-diagnostics/application-verification-plan.json
  python3 scripts/ci/avl_android_evidence.py \
    --inventory app/build/ci-diagnostics/application-verification-ledger.json \
    --junit-root app/build/outputs/androidTest-results/connected/debug \
    --source-sha "${AVL_SOURCE_SHA:?AVL_SOURCE_SHA is required}" \
    --pr-head-sha "${PR_HEAD_SHA:?PR_HEAD_SHA is required}" \
    --run-id "${AVL_RUN_ID:?AVL_RUN_ID is required}" \
    --run-attempt "${AVL_RUN_ATTEMPT:?AVL_RUN_ATTEMPT is required}" \
    --scope "${AVL_SCOPE:?AVL_SCOPE is required}" \
    --api-level "${ANDROID_API_LEVEL:-34}" \
    --abi "${ANDROID_ABI:-x86_64}" \
    --target "${ANDROID_TARGET:-default}" \
    --package "${INSTRUMENTATION_PACKAGE:-}" \
    --output app/build/ci-diagnostics/avl-android-evidence.json
fi
exit "$result"
 "$output_file"; then
      echo "::error::Android instrumentation probe did not report a passing JUnit result: $label (exit=$probe_status)."
      return 1
    fi
    echo "SHIZUKU_INSTRUMENTATION_PROBE_PASSED label=$label selector=$test_selector"
  }

  if [ "$result" -eq 0 ]; then
    run_shizuku_probe \
      "com.maino.evolve.network.ShizukuRuntimeInstrumentedTest#officialManagerGrantIsObservedAgainstTheLiveBinder" \
      "post-install official Manager grant" \
      "$probe_results/shizuku-post-install-grant.txt" || result=1
  fi
fi

if [ "$result" -eq 0 ] && [ -z "${INSTRUMENTATION_PACKAGE:-}" ]; then
  echo "Running host-side official Shizuku Manager authorization revocation..."
  if ! python3 scripts/ci/revoke_shizuku_authorization.py; then
    result=1
  else
    run_shizuku_probe \
      "com.maino.evolve.network.ShizukuRevocationPostCheckTest#actualManagerRevocationFallsBackAfterFreshProcessRestart" \
      "fresh-process post-revocation fallback" \
      "$probe_results/shizuku-post-revocation-fallback.txt" || result=1
    if [ "$result" -eq 0 ]; then
      python3 scripts/ci/android_instrumentation_junit.py \
        --junit-root "$android_results" \
        --grant-output "$probe_results/shizuku-post-install-grant.txt" \
        --revocation-output "$probe_results/shizuku-post-revocation-fallback.txt" || result=1
    fi
    if [ "$result" -eq 0 ]; then
      echo "Shizuku post-install grant, official host-side revocation, fresh-process fallback, and JUnit evidence reconciliation passed."
    fi
  fi
fi

if [ "$result" -ne 0 ]; then
  mkdir -p app/build/reports/androidTests/connected/debug
  adb logcat -d -v threadtime > app/build/reports/androidTests/connected/debug/emulator-logcat.txt || true
  adb shell getprop > app/build/reports/androidTests/connected/debug/emulator-properties.txt || true
  adb shell service list > app/build/reports/androidTests/connected/debug/emulator-services.txt || true
else
  echo "Generating Android AVL evidence while the exact API 34 emulator is still online..."
  mkdir -p app/build/ci-diagnostics
  python3 scripts/ci/application_verification_ledger.py \
    --output app/build/ci-diagnostics/application-verification-ledger.json \
    --plan-output app/build/ci-diagnostics/application-verification-plan.json
  python3 scripts/ci/avl_android_evidence.py \
    --inventory app/build/ci-diagnostics/application-verification-ledger.json \
    --junit-root app/build/outputs/androidTest-results/connected/debug \
    --source-sha "${AVL_SOURCE_SHA:?AVL_SOURCE_SHA is required}" \
    --pr-head-sha "${PR_HEAD_SHA:?PR_HEAD_SHA is required}" \
    --run-id "${AVL_RUN_ID:?AVL_RUN_ID is required}" \
    --run-attempt "${AVL_RUN_ATTEMPT:?AVL_RUN_ATTEMPT is required}" \
    --scope "${AVL_SCOPE:?AVL_SCOPE is required}" \
    --api-level "${ANDROID_API_LEVEL:-34}" \
    --abi "${ANDROID_ABI:-x86_64}" \
    --target "${ANDROID_TARGET:-default}" \
    --package "${INSTRUMENTATION_PACKAGE:-}" \
    --output app/build/ci-diagnostics/avl-android-evidence.json
fi
exit "$result"
