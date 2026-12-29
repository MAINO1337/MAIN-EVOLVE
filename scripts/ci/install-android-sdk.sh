#!/usr/bin/env bash
set -euo pipefail

readonly ANDROID_PLATFORM="platforms;android-37.1"
readonly ANDROID_BUILD_TOOLS="build-tools;36.0.0"

sdkmanager_bin="$(command -v sdkmanager || true)"
if [[ -z "${sdkmanager_bin}" ]]; then
  for sdk_root in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
    candidate="${sdk_root%/}/cmdline-tools/latest/bin/sdkmanager"
    if [[ -n "${sdk_root}" && -x "${candidate}" ]]; then
      sdkmanager_bin="${candidate}"
      break
    fi
  done
fi

if [[ -z "${sdkmanager_bin}" || ! -x "${sdkmanager_bin}" ]]; then
  echo "::error::Android sdkmanager was not found; ANDROID_HOME=${ANDROID_HOME:-unset}, ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-unset}" >&2
  exit 1
fi

set +o pipefail
yes | "${sdkmanager_bin}" --licenses >/dev/null
license_status=$?
set -o pipefail
if (( license_status != 0 )); then
  echo "::error::Android SDK license acceptance failed with exit code ${license_status}." >&2
  exit "${license_status}"
fi
"${sdkmanager_bin}" --install "${ANDROID_PLATFORM}" "${ANDROID_BUILD_TOOLS}"

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -n "${sdk_root}" ]]; then
  test -s "${sdk_root}/platforms/android-37.1/android.jar"
  test -x "${sdk_root}/build-tools/36.0.0/aapt2"
fi
echo "Android SDK platform 37 and Build Tools 36.0.0 are installed and verified."
