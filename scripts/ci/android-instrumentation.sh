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

python3 scripts/ci/test_shizuku_manager_ui.py

# Install the official Shizuku Manager release and start its ADB-shell backend.
# Both the APK bytes and signing certificate are pinned; no third-party mirror,
# mutable latest URL, pm grant, or mocked authorization path is permitted.
SHIZUKU_VERSION="13.6.0"
SHIZUKU_PACKAGE="moe.shizuku.privileged.api"
SHIZUKU_APK_NAME="shizuku-v13.6.0.r1086.2650830c-release.apk"
SHIZUKU_APK_SHA256="6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f"
SHIZUKU_SIGNER_SHA256="268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30"
# Gradle's connected instrumentation task clears its reports directory.
# Keep setup evidence in RUNNER_TEMP and publish it after Gradle finishes.
SHIZUKU_ARTIFACT_DIAGNOSTICS="app/build/reports/androidTests/connected/debug/shizuku-ci"
SHIZUKU_DIAGNOSTICS="$RUNNER_TEMP/shizuku-ci-diagnostics"
mkdir -p "$SHIZUKU_DIAGNOSTICS"
preserve_shizuku_diagnostics() {
  mkdir -p "$SHIZUKU_ARTIFACT_DIAGNOSTICS"
  cp -a "$SHIZUKU_DIAGNOSTICS/." "$SHIZUKU_ARTIFACT_DIAGNOSTICS/"
}
trap preserve_shizuku_diagnostics EXIT
shizuku_apk="$RUNNER_TEMP/$SHIZUKU_APK_NAME"
shizuku_signature="$SHIZUKU_DIAGNOSTICS/apk-signature.txt"

echo "Installing pinned official Shizuku Manager v$SHIZUKU_VERSION..."
curl --fail --location --retry 3 --retry-delay 2 --connect-timeout 20 --max-time 180 \
  "https://github.com/RikkaApps/Shizuku/releases/download/v$SHIZUKU_VERSION/$SHIZUKU_APK_NAME" \
  --output "$shizuku_apk"
echo "$SHIZUKU_APK_SHA256  $shizuku_apk" | sha256sum --check -
apksigner="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
if [ -z "$apksigner" ]; then
  echo "::error::Android apksigner was not found; refusing to install an unverified Shizuku APK."
  exit 1
fi
"$apksigner" verify --verbose --print-certs "$shizuku_apk" > "$shizuku_signature"
if ! grep -Eiq "certificate SHA-256 digest: *$SHIZUKU_SIGNER_SHA256" "$shizuku_signature"; then
  echo "::error::Shizuku APK signer certificate does not match the pinned Rikka certificate."
  cat "$shizuku_signature"
  exit 1
fi
adb install -r "$shizuku_apk"
installed_version="$(adb shell dumpsys package "$SHIZUKU_PACKAGE" | sed -n 's/^[[:space:]]*versionName=//p' | head -n 1 | tr -d '\r')"
if [ "$installed_version" != "13.6.0.r1086.2650830c" ]; then
  echo "::error::Unexpected installed Shizuku Manager version: $installed_version"
  exit 1
fi
adb shell monkey -p "$SHIZUKU_PACKAGE" -c android.intent.category.LAUNCHER 1 >/dev/null

echo "Starting Shizuku using the official v13.6.0 libshizuku.so ADB-shell command..."
adb shell "set -e; pm_path=\$(pm path $SHIZUKU_PACKAGE | head -n 1); apk_path=\${pm_path#package:}; shizuku_bin=\$(find \"\$(dirname \"\$apk_path\")/lib\" -type f -name libshizuku.so | head -n 1); test -n \"\$shizuku_bin\"; nohup \"\$shizuku_bin\" >/data/local/tmp/shizuku-ci-server.log 2>&1 </dev/null &"
# Shizuku delivers its client Binder through each app's
# ${packageName}.shizuku ContentProvider; it is not a named Android
# ServiceManager service. "service list | grep shizuku" is therefore not a
# valid readiness check and can reject a healthy, running Shizuku server.
# Require a live server process and a successful provider handoff to Manager.
# EVOLVE's own Binder delivery is verified by the instrumentation test after
# Gradle installs and launches the EVOLVE app.
shizuku_ready=false
shizuku_server_pid=""
manager_binder_delivery=""
for attempt in $(seq 1 60); do
  shizuku_server_pid="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  manager_binder_delivery="$(adb logcat -d -v brief -s Service:I 2>/dev/null | grep -F "send binder to user app $SHIZUKU_PACKAGE" | tail -n 1 || true)"
  if [ -n "$shizuku_server_pid" ] && [ -n "$manager_binder_delivery" ]; then
    shizuku_ready=true
    break
  fi
  sleep 2
done
adb shell service list > "$SHIZUKU_DIAGNOSTICS/android-services.txt" 2>&1 || true
adb shell ps -A > "$SHIZUKU_DIAGNOSTICS/android-processes.txt" 2>&1 || true
adb logcat -d -v threadtime | grep -i shizuku > "$SHIZUKU_DIAGNOSTICS/shizuku-logcat.txt" || true
if [ "$shizuku_ready" != "true" ]; then
  adb shell cat /data/local/tmp/shizuku-ci-server.log > "$SHIZUKU_DIAGNOSTICS/server.log" 2>&1 || true
  adb logcat -d -v threadtime > "$SHIZUKU_DIAGNOSTICS/emulator-logcat-on-shizuku-startup-failure.txt" 2>&1 || true
  adb shell dumpsys activity providers > "$SHIZUKU_DIAGNOSTICS/activity-providers.txt" 2>&1 || true
  echo "::error::Shizuku server process and successful Manager Binder handoff were not both observed within 120 seconds."
  exit 1
fi
adb shell cat /data/local/tmp/shizuku-ci-server.log > "$SHIZUKU_DIAGNOSTICS/server.log" 2>&1 || true
printf 'manager_version=%s\nmanager_package=%s\nserver_pid=%s\nmanager_binder_delivery=confirmed\npermission_authorization=awaiting_real_manager_confirmation_ui\n' "$installed_version" "$SHIZUKU_PACKAGE" "$shizuku_server_pid" > "$SHIZUKU_DIAGNOSTICS/setup-state.txt"
echo "Shizuku server is running and its Manager Binder handoff is confirmed. The EVOLVE instrumentation test must still obtain real authorization through Shizuku Manager's confirmation UI."

set +e
gradle_args=(--build-cache --parallel --max-workers=2 connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.allowRadioToggle=true -Pandroid.testInstrumentationRunnerArguments.notClass=com.maino.evolve.compat.ShizukuPermissionLifecycleDeviceTest --stacktrace --console=plain)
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
      if [[ "$test_class" == *".ShizukuDeviceControlDeviceTest" ]]; then
        echo "::error::Shizuku authorization/Binder integration failures are not auto-retried; preserving the original evidence."
        retry_failed=1
        continue
      fi
      echo "::group::Targeted instrumentation retry: $test_class"
      adb shell pm clear com.maino.evolve >/dev/null 2>&1 || true
      set +e
      gradle --build-cache --parallel --max-workers=2 connectedDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
        -Pandroid.testInstrumentationRunnerArguments.allowRadioToggle=true \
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

# A successful Gradle exit is not enough: the real Shizuku integration class
# must be present in JUnit XML, and none of its seven tests may be skipped.
if [ "$result" -eq 0 ]; then
  if ! python3 - <<'PY'
import pathlib
import sys
import xml.etree.ElementTree as ET

root = pathlib.Path("app/build/outputs/androidTest-results")
reports = list(root.rglob("*.xml")) if root.exists() else []
cases = []
for report in reports:
    try:
        tree = ET.parse(report)
    except (ET.ParseError, OSError):
        continue
    cases.extend(
        case for case in tree.iter("testcase")
        if case.attrib.get("classname", "").endswith(".ShizukuDeviceControlDeviceTest")
    )

expected = 7
if len(cases) != expected:
    print(f"::error::Expected {expected} Shizuku integration test cases in JUnit XML, found {len(cases)}.")
    sys.exit(1)
skipped = [case.attrib.get("name", "?") for case in cases if case.find("skipped") is not None]
failed = [case.attrib.get("name", "?") for case in cases if case.find("failure") is not None or case.find("error") is not None]
if skipped or failed:
    print(f"::error::Shizuku integration tests were skipped or failed. skipped={skipped}; failed={failed}")
    sys.exit(1)
required = "shizukuPermissionIsGrantedAndProductionUserServiceBindsThroughBinder"
if not any(case.attrib.get("name") == required for case in cases):
    print("::error::The real authorization + production Binder proof test is missing.")
    sys.exit(1)
print(f"Verified {len(cases)}/{expected} Shizuku integration tests passed with zero skips.")
PY
  then
    result=1
  else
    sed -i 's/permission_authorization=.*/permission_authorization=instrumentation_client_granted; production_app_package_permission=awaiting_lifecycle_test/' "$SHIZUKU_DIAGNOSTICS/setup-state.txt"
  fi
fi

# Capture post-test state so the artifact records the actual authorization run.
adb shell service list > "$SHIZUKU_DIAGNOSTICS/android-services-after-tests.txt" 2>&1 || true
adb shell ps -A > "$SHIZUKU_DIAGNOSTICS/android-processes-after-tests.txt" 2>&1 || true
adb logcat -d -v threadtime | grep -i shizuku > "$SHIZUKU_DIAGNOSTICS/shizuku-logcat-after-tests.txt" || true
adb shell cat /data/local/tmp/shizuku-ci-server.log > "$SHIZUKU_DIAGNOSTICS/server-after-tests.log" 2>&1 || true

# Host-controlled official Manager revocation/re-grant. Host ADB survives EVOLVE force-stop.
if [ "$result" -eq 0 ]; then
  lifecycle_class="com.maino.evolve.compat.ShizukuPermissionLifecycleDeviceTest"
  evolve_apk="app/build/outputs/apk/debug/app-debug.apk"
  evolve_test_apk="app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
  wait_for_evolve_package() {
    local package="com.maino.evolve" attempt devices="" boot_completed="" package_service="" package_path=""
    if [ "$#" -gt 0 ] && [ -n "$1" ]; then package="$1"; fi
    for attempt in $(seq 1 60); do
      adb start-server >/dev/null 2>&1 || true
      adb reconnect offline >/dev/null 2>&1 || true
      devices="$(adb devices -l 2>&1 || true)"
      if printf '%s\n' "$devices" | grep -Eq '^emulator-[0-9]+[[:space:]]+device([[:space:]]|$)'; then
        boot_completed="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
        package_service="$(adb shell service check package 2>&1 || true)"
        if [ "$boot_completed" = "1" ] && printf '%s\n' "$package_service" | grep -Fq "Service package: found"; then
          package_path="$(adb shell pm path "$package" 2>&1 || true)"
          if printf '%s\n' "$package_path" | grep -Fq "package:"; then
            echo "Android package is registered with PackageManager: $package_path"
            return 0
          fi
        fi
      fi
      if [ $((attempt % 5)) -eq 0 ]; then
        echo "Waiting for package $package / ADB readiness attempt $attempt/60; devices=$devices; boot=$boot_completed; package_service=$package_service; package_path=$package_path"
      fi
      sleep 2
    done
    {
      echo "Android package $package did not become available through PackageManager."
      adb devices -l 2>&1 || true
      adb shell getprop sys.boot_completed 2>&1 || true
      adb shell service check package 2>&1 || true
      adb shell pm path "$package" 2>&1 || true
    } > "$SHIZUKU_DIAGNOSTICS/android-package-readiness-failure.txt"
    cat "$SHIZUKU_DIAGNOSTICS/android-package-readiness-failure.txt"
    return 1
  }

  install_evolve_debug_apk() {
    local attempt install_output
    if [ ! -s "$evolve_apk" ]; then
      echo "::error::The debug EVOLVE APK is missing: $evolve_apk"
      return 1
    fi
    for attempt in $(seq 1 3); do
      echo "Installing EVOLVE debug APK after Android test-runner cleanup (attempt $attempt/3)..."
      install_output="$(adb install -r "$evolve_apk" 2>&1 || true)"
      printf '%s\n' "$install_output"
      if printf '%s\n' "$install_output" | grep -Fq "Success" && wait_for_evolve_package; then
        return 0
      fi
      adb start-server >/dev/null 2>&1 || true
      adb reconnect offline >/dev/null 2>&1 || true
      sleep 3
    done
    echo "::error::EVOLVE could not be installed and registered after bounded ADB/PackageManager recovery."
    return 1
  }

  install_evolve_test_apk() {
    local attempt install_output instrumentation_list
    if [ ! -s "$evolve_test_apk" ]; then
      echo "::error::The Android test APK is missing: $evolve_test_apk"
      return 1
    fi
    for attempt in $(seq 1 3); do
      echo "Installing EVOLVE instrumentation APK (attempt $attempt/3)..."
      install_output="$(adb install -r "$evolve_test_apk" 2>&1 || true)"
      printf '%s\n' "$install_output"
      if printf '%s\n' "$install_output" | grep -Fq "Success" && wait_for_evolve_package com.maino.evolve.test; then
        instrumentation_list="$(adb shell pm list instrumentation 2>&1 || true)"
        if printf '%s\n' "$instrumentation_list" | grep -Fq "com.maino.evolve.test/androidx.test.runner.AndroidJUnitRunner"; then
          return 0
        fi
        echo "::error::Installed test APK did not register the expected AndroidJUnitRunner component."
        printf '%s\n' "$instrumentation_list"
      fi
      adb start-server >/dev/null 2>&1 || true
      adb reconnect offline >/dev/null 2>&1 || true
      sleep 3
    done
    echo "::error::EVOLVE instrumentation APK could not be installed and registered."
    return 1
  }

  run_direct_instrumentation() {
    local label="$1"
    shift
    local output="$SHIZUKU_DIAGNOSTICS/instrumentation-$label.txt"
    local instrumentation_exit=0
    adb shell am instrument -w "$@" com.maino.evolve.test/androidx.test.runner.AndroidJUnitRunner > "$output" 2>&1 || instrumentation_exit=$?
    cat "$output"
    if [ "$instrumentation_exit" -ne 0 ] || grep -Fq "FAILURES!!!" "$output" || ! grep -Fq 'OK (1 test)' "$output"; then
      echo "::error::Direct AndroidJUnitRunner session '$label' did not report exactly one passing test (exit=$instrumentation_exit)."
      return 1
    fi
    return 0
  }

  read_evolve_permission() {
    local package_dump permission_output
    package_dump="$(adb shell dumpsys package com.maino.evolve 2>&1 || true)"
    {
      echo "===== PackageManager permission snapshot ====="
      printf '%s\n' "$package_dump"
    } > "$SHIZUKU_DIAGNOSTICS/package-permission-latest.txt"
    if printf '%s\n' "$package_dump" | grep -Eq 'moe\.shizuku\.manager\.permission\.API_V23:[[:space:]]*granted=true'; then
      echo granted
      return 0
    fi
    if printf '%s\n' "$package_dump" | grep -Eq 'moe\.shizuku\.manager\.permission\.API_V23:[[:space:]]*granted=false'; then
      echo denied
      return 0
    fi
    permission_output="$(adb shell pm check-permission moe.shizuku.manager.permission.API_V23 com.maino.evolve 2>&1 || true)"
    {
      echo "===== pm check-permission fallback ====="
      printf '%s\n' "$permission_output"
    } >> "$SHIZUKU_DIAGNOSTICS/package-permission-latest.txt"
    if printf '%s\n' "$permission_output" | grep -Eiq 'Granted:[[:space:]]*true'; then
      echo granted
    elif printf '%s\n' "$permission_output" | grep -Eiq 'Granted:[[:space:]]*false'; then
      echo denied
    elif printf '%s\n' "$permission_output" | grep -Eiq '(^|[^[:alpha:]])denied([^[:alpha:]]|$)'; then
      echo denied
    elif printf '%s\n' "$permission_output" | grep -Eiq '(^|[^[:alpha:]])granted([^[:alpha:]]|$)'; then
      echo granted
    else
      echo unknown
    fi
  }

  # UTP uninstalls both APKs after each connected test session. Reinstall
  # EVOLVE and wait for ADB + PackageManager to become responsive before
  # querying permissions or launching the host-controlled lifecycle flow.
  if [ ! -s "$evolve_apk" ]; then
    echo "::error::The debug EVOLVE APK is missing after the instrumentation build: $evolve_apk"
    result=1
  elif ! install_evolve_debug_apk; then
    result=1
  fi

  # The Gradle/UTP suite uninstalls both APKs after completion. Reinstall
  # the app + test APKs, then request Shizuku through the app's real
  # Shizuku.requestPermission flow. This registers the package with Manager
  # and obtains consent through its official confirmation UI.
  if [ "$result" -eq 0 ]; then
    if ! install_evolve_test_apk; then
      result=1
    elif ! run_direct_instrumentation "initial-manager-authorization" \
      -e class "com.maino.evolve.compat.ShizukuDeviceControlDeviceTest#shizukuPermissionIsGrantedAndProductionUserServiceBindsThroughBinder"; then
      echo "::error::Initial official Shizuku Manager permission request/Binder setup test failed."
      result=1
    fi
  fi

  lifecycle_server_before="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  lifecycle_permission_after_initial_authorisation="$(read_evolve_permission)"
  adb shell dumpsys package com.maino.evolve > "$SHIZUKU_DIAGNOSTICS/package-state-after-initial-authorisation.txt" 2>&1 || true
  if [ "$lifecycle_permission_after_initial_authorisation" != granted ]; then
    echo "::error::Official initial Shizuku Manager confirmation did not grant PackageManager permission."
    result=1
  fi
  lifecycle_launch_log="$SHIZUKU_DIAGNOSTICS/evolve-explicit-launch.txt"
  lifecycle_launch_resolution="$SHIZUKU_DIAGNOSTICS/evolve-launch-resolution.txt"

  # Android 14's Monkey returns -4 (ADB exit 252) when its package-filtered
  # launcher query produces no eligible activities. That is a Monkey
  # discovery failure, not evidence that the declared exported Activity
  # cannot be started. Use the manifest's exact component for this
  # deterministic lifecycle setup, and retain resolver/launch diagnostics.
  {
    echo "package=com.maino.evolve"
    echo "component=com.maino.evolve/.MainActivity"
    adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN \
      -c android.intent.category.LAUNCHER com.maino.evolve 2>&1 || true
    adb shell dumpsys package com.maino.evolve 2>&1 || true
  } > "$lifecycle_launch_resolution"

  set +e
  adb shell am start -W -n com.maino.evolve/.MainActivity > "$lifecycle_launch_log" 2>&1
  lifecycle_launch_exit=$?
  set -e
  cat "$lifecycle_launch_log"

  lifecycle_launch_status="$(grep -E '^Status: ' "$lifecycle_launch_log" | tail -n 1 | tr -d '\r' || true)"
  if [ "$lifecycle_launch_exit" -ne 0 ] || [ "$lifecycle_launch_status" != "Status: ok" ]; then
    adb shell dumpsys activity activities > "$SHIZUKU_DIAGNOSTICS/evolve-activity-state-after-launch-failure.txt" 2>&1 || true
    adb logcat -d -v threadtime > "$SHIZUKU_DIAGNOSTICS/evolve-logcat-after-launch-failure.txt" 2>&1 || true
    echo "::error::Explicit EVOLVE MainActivity launch failed: exit=$lifecycle_launch_exit status=${lifecycle_launch_status:-missing}. See captured resolver, activity and logcat diagnostics."
    result=1
  fi

  lifecycle_app_before=""
  for attempt in $(seq 1 30); do
    lifecycle_app_before="$(adb shell pidof com.maino.evolve 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
    [ -n "$lifecycle_app_before" ] && break
    sleep 1
  done
  lifecycle_permission_before="$(read_evolve_permission)"
  lifecycle_revoke_ui_exit=125; lifecycle_fallback_exit=125; lifecycle_regrant_confirmation_exit=125; lifecycle_binder_recovery_exit=125
  lifecycle_permission_after_revoke=unknown; lifecycle_permission_after_fallback=unknown; lifecycle_permission_after_regrant=unknown
  lifecycle_server_after_revoke=""; lifecycle_server_after_fallback=""; lifecycle_server_after_regrant=""
  lifecycle_app_after_revoke=""; lifecycle_app_after_fallback=""; lifecycle_app_after_regrant=""
  lifecycle_fallback_marker=missing; lifecycle_binder_marker=missing
  if [ -z "$lifecycle_server_before" ] || [ -z "$lifecycle_app_before" ] || [ "$lifecycle_permission_before" != granted ]; then
    echo "::error::Lifecycle precondition failed: expected granted permission and live EVOLVE/Shizuku processes."
    result=1
  else
    printf 'permission_before=%s\napp_pid_before=%s\nserver_pid_before=%s\n' "$lifecycle_permission_before" "$lifecycle_app_before" "$lifecycle_server_before" > "$SHIZUKU_DIAGNOSTICS/lifecycle-baseline.txt"
    set +e
    python3 scripts/ci/shizuku_manager_ui.py revoke --package com.maino.evolve --diagnostics "$SHIZUKU_DIAGNOSTICS" > "$SHIZUKU_DIAGNOSTICS/manager-revoke-ui.log" 2>&1
    lifecycle_revoke_ui_exit=$?
    set -e
    cat "$SHIZUKU_DIAGNOSTICS/manager-revoke-ui.log"
    for attempt in $(seq 1 45); do
      lifecycle_permission_after_revoke="$(read_evolve_permission)"
      [ "$lifecycle_permission_after_revoke" = denied ] && break
      sleep 1
    done
    for attempt in $(seq 1 30); do
      lifecycle_app_after_revoke="$(adb shell pidof com.maino.evolve 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
      [ -z "$lifecycle_app_after_revoke" ] && break
      sleep 1
    done
    lifecycle_server_after_revoke="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
    adb shell dumpsys package com.maino.evolve > "$SHIZUKU_DIAGNOSTICS/package-state-after-revoke.txt" 2>&1 || true
    adb logcat -d -v threadtime | grep -E 'EvolveShizukuLifecycle|Shizuku' > "$SHIZUKU_DIAGNOSTICS/lifecycle-logcat-after-revoke.txt" || true
    if [ "$lifecycle_revoke_ui_exit" -ne 0 ] || [ "$lifecycle_permission_after_revoke" != denied ] || [ -n "$lifecycle_app_after_revoke" ] || [ "$lifecycle_server_after_revoke" != "$lifecycle_server_before" ]; then
      echo "::error::Manager revocation failed UI, denied-permission, app-death, or stable-server assertions."
      result=1
    else
      if run_direct_instrumentation "fresh-process-fallback" \
        -e class "$lifecycle_class#freshProcessFallsBackWithoutPrivilege" \
        -e expectedOldAppPid "$lifecycle_app_before" \
        -e expectedServerPid "$lifecycle_server_before"; then
        lifecycle_fallback_exit=0
      else
        lifecycle_fallback_exit=$?
      fi
      lifecycle_permission_after_fallback="$(read_evolve_permission)"
      adb shell dumpsys package com.maino.evolve > "$SHIZUKU_DIAGNOSTICS/package-state-after-fallback.txt" 2>&1 || true
      lifecycle_server_after_fallback="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
      lifecycle_fallback_marker="$(adb logcat -d -v threadtime | grep -F 'FRESH_PROCESS_FALLBACK_CONFIRMED' | tail -n 1 || true)"
      lifecycle_app_after_fallback="$(printf '%s\n' "$lifecycle_fallback_marker" | sed -n 's/.*newAppPid=\([0-9][0-9]*\).*/\1/p')"
      lifecycle_fallback_app_state="$SHIZUKU_DIAGNOSTICS/evolve-state-after-fallback.txt"
      lifecycle_fallback_preferences=""
      for attempt in $(seq 1 30); do
        lifecycle_fallback_preferences="$(adb shell run-as com.maino.evolve cat shared_prefs/shizuku_lifecycle_ci.xml 2>&1 || true)"
        if printf '%s\n' "$lifecycle_fallback_preferences" | grep -Fq "PERMISSION_REQUIRED" && printf '%s\n' "$lifecycle_fallback_preferences" | grep -Fq "value=\"$lifecycle_app_after_fallback\""; then
          break
        fi
        sleep 1
      done
      printf '%s\n' "$lifecycle_fallback_preferences" > "$lifecycle_fallback_app_state"
      lifecycle_expected_app_pid_line="value=\"$lifecycle_app_after_fallback\""
      if [ -z "$lifecycle_app_after_fallback" ] || [ "$lifecycle_app_after_fallback" = "$lifecycle_app_before" ] || ! grep -Fq 'PERMISSION_REQUIRED' "$lifecycle_fallback_app_state" || ! grep -Fq "$lifecycle_expected_app_pid_line" "$lifecycle_fallback_app_state"; then
        echo "::error::Direct fresh-process instrumentation did not persist a new denied-permission PID in PERMISSION_REQUIRED."
        result=1
      fi
      if [ "$lifecycle_fallback_exit" -ne 0 ] || [ "$lifecycle_permission_after_fallback" != denied ] || [ "$lifecycle_server_after_fallback" != "$lifecycle_server_before" ] || [ -z "$lifecycle_app_after_fallback" ] || [ -z "$lifecycle_fallback_marker" ]; then
        echo "::error::Fresh-process fail-closed fallback failed instrumentation or independent host assertions."
        result=1
      fi
    fi
    # Re-request permission through the official Shizuku Manager confirmation
    # UI. This preserves the real consent path and avoids a Manager list entry
    # disappearing when UTP uninstalls/reinstalls the target package.
    lifecycle_permission_current="$(read_evolve_permission)"
    lifecycle_regrant_confirmation_exit=125
    if [ "$lifecycle_permission_current" = denied ]; then
      if run_direct_instrumentation "official-manager-regrant" \
        -e class "com.maino.evolve.compat.ShizukuDeviceControlDeviceTest#shizukuPermissionIsGrantedAndProductionUserServiceBindsThroughBinder"; then
        lifecycle_regrant_confirmation_exit=0
      else
        lifecycle_regrant_confirmation_exit=$?
      fi
    else
      echo "::error::Expected denied PackageManager permission before official re-grant; found $lifecycle_permission_current."
      result=1
    fi
    lifecycle_permission_after_regrant="$(read_evolve_permission)"
    adb shell dumpsys package com.maino.evolve > "$SHIZUKU_DIAGNOSTICS/package-state-after-manager-regrant.txt" 2>&1 || true
    lifecycle_server_after_regrant="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
    if [ "$lifecycle_regrant_confirmation_exit" -ne 0 ] || [ "$lifecycle_permission_after_regrant" != granted ] || [ "$lifecycle_server_after_regrant" != "$lifecycle_server_before" ]; then
      echo "::error::Official Shizuku Manager confirmation UI did not restore permission while preserving the Shizuku server."
      result=1
    else
      # Force-stop after consent so Binder recovery must start a new EVOLVE
      # process, rather than relying on a surviving pre-regrant client.
      adb shell am force-stop com.maino.evolve || true
      lifecycle_app_after_regrant=""
      for attempt in $(seq 1 30); do
        lifecycle_app_after_regrant="$(adb shell pidof com.maino.evolve 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
        [ -z "$lifecycle_app_after_regrant" ] && break
        sleep 1
      done
      if [ -n "$lifecycle_app_after_regrant" ]; then
        echo "::error::EVOLVE process did not stop before fresh-process Binder recovery."
        result=1
      fi
      if run_direct_instrumentation "binder-recovery-after-manager-regrant" \
        -e class "$lifecycle_class#productionBinderRecoversAfterOfficialManagerRegrant" \
        -e expectedServerPid "$lifecycle_server_before"; then
        lifecycle_binder_recovery_exit=0
      else
        lifecycle_binder_recovery_exit=$?
      fi
      lifecycle_server_after_regrant="$(adb shell pidof shizuku_server 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
      lifecycle_binder_marker="$(adb logcat -d -v threadtime | grep -F 'OFFICIAL_MANAGER_REGRANT_CONFIRMED' | tail -n 1 || true)"
      lifecycle_app_after_regrant="$(printf '%s\n' "$lifecycle_binder_marker" | sed -n 's/.*appPid=\([0-9][0-9]*\).*/\1/p')"
      if [ "$lifecycle_binder_recovery_exit" -ne 0 ] || [ "$lifecycle_server_after_regrant" != "$lifecycle_server_before" ] || [ -z "$lifecycle_binder_marker" ] || [ -z "$lifecycle_app_after_regrant" ] || [ "$lifecycle_app_after_regrant" = "$lifecycle_app_after_fallback" ] || ! printf '%s\n' "$lifecycle_binder_marker" | grep -Fq 'uid=2000 permission=granted'; then
        echo "::error::Fresh-process production Binder recovery after official Manager re-grant failed."
        result=1
      fi
    fi
    {
      printf 'permission_before=%s\napp_pid_before=%s\nserver_pid_before=%s\n' "$lifecycle_permission_before" "$lifecycle_app_before" "$lifecycle_server_before"
      printf 'revoke_ui_exit=%s\npermission_after_official_manager_revoke=%s\nevolve_pid_after_revoke=%s\nserver_pid_after_revoke=%s\n' "$lifecycle_revoke_ui_exit" "$lifecycle_permission_after_revoke" "${lifecycle_app_after_revoke:-stopped}" "$lifecycle_server_after_revoke"
      printf 'fresh_process_fallback_exit=%s\npermission_after_fallback=%s\nevolve_pid_after_fallback=%s\nserver_pid_after_fallback=%s\nfallback_marker=%s\n' "$lifecycle_fallback_exit" "$lifecycle_permission_after_fallback" "$lifecycle_app_after_fallback" "$lifecycle_server_after_fallback" "${lifecycle_fallback_marker:-missing}"
      printf 'regrant_confirmation_test_exit=%s\npermission_after_official_manager_regrant=%s\nbinder_recovery_exit=%s\nevolve_pid_after_regrant=%s\nserver_pid_after_regrant=%s\nbinder_recovery_marker=%s\n' "$lifecycle_regrant_confirmation_exit" "$lifecycle_permission_after_regrant" "$lifecycle_binder_recovery_exit" "$lifecycle_app_after_regrant" "$lifecycle_server_after_regrant" "${lifecycle_binder_marker:-missing}"
    } > "$SHIZUKU_DIAGNOSTICS/permission-lifecycle-evidence.txt"
    adb shell dumpsys package com.maino.evolve > "$SHIZUKU_DIAGNOSTICS/package-state-after-lifecycle.txt" 2>&1 || true
    adb logcat -d -v threadtime | grep -E 'EvolveShizukuLifecycle|EvolveShizuku|Shizuku' > "$SHIZUKU_DIAGNOSTICS/lifecycle-logcat-final.txt" || true
  fi
fi

if [ "$result" -ne 0 ]; then
  mkdir -p app/build/reports/androidTests/connected/debug
  adb logcat -d -v threadtime > app/build/reports/androidTests/connected/debug/emulator-logcat.txt || true
  adb shell getprop > app/build/reports/androidTests/connected/debug/emulator-properties.txt || true
  adb shell service list > app/build/reports/androidTests/connected/debug/emulator-services.txt || true
fi
exit "$result"
