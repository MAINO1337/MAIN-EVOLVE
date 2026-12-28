#!/usr/bin/env python3
"""Regression tests for instrumentation first-failure verdict handling."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("android-instrumentation.sh")


class InstrumentationRetryPolicyTests(unittest.TestCase):
    def test_successful_targeted_retry_does_not_erase_initial_suite_failure(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            fake_bin = root / "bin"
            fake_bin.mkdir()
            state = root / "gradle-first-run-done"

            adb = fake_bin / "adb"
            adb.write_text(
                """#!/usr/bin/env bash
if [[ "$1" == "devices" ]]; then
  printf 'List of devices attached\\nemulator-5554 device\\n'
  exit 0
fi
if [[ "$1" == "shell" ]]; then
  shift
  case "$*" in
    "getprop sys.boot_completed") echo 1 ;;
    "service check package") echo "Service package: found" ;;
    "getprop ro.build.version.sdk") echo 34 ;;
    "pm list packages") echo "package:com.maino.evolve" ;;
    "pm clear com.maino.evolve") exit 0 ;;
    "getprop") echo "ro.build.version.sdk=34" ;;
    "service list") echo "package service" ;;
    *) exit 0 ;;
  esac
  exit 0
fi
if [[ "$1" == "logcat" ]]; then
  echo "fake emulator log"
  exit 0
fi
exit 0
""",
                encoding="utf-8",
            )
            adb.chmod(0o755)

            gradle = fake_bin / "gradle"
            gradle.write_text(
                """#!/usr/bin/env bash
if [[ ! -f "$FAKE_GRADLE_STATE" ]]; then
  touch "$FAKE_GRADLE_STATE"
  mkdir -p app/build/outputs/androidTest-results/connected/debug
  cat > app/build/outputs/androidTest-results/connected/debug/TEST-flaky.xml <<'XML'
<testsuite tests="1" failures="1">
  <testcase classname="com.maino.evolve.ui.FlakyJourneyTest" name="initialFailure">
    <failure message="simulated first-run failure"/>
  </testcase>
</testsuite>
XML
  exit 1
fi
# The targeted retry passes. The original full-suite failure must still fail CI.
exit 0
""",
                encoding="utf-8",
            )
            gradle.chmod(0o755)

            environment = os.environ.copy()
            environment["PATH"] = str(fake_bin) + os.pathsep + environment.get("PATH", "")
            environment["FAKE_GRADLE_STATE"] = str(state)
            environment["ANDROID_I_WANT_MY_TCG"] = "yes"

            result = subprocess.run(
                ["bash", str(SCRIPT)],
                cwd=root,
                env=environment,
                capture_output=True,
                text=True,
                timeout=10,
            )

            self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
            self.assertIn("Targeted instrumentation retry: com.maino.evolve.ui.FlakyJourneyTest", result.stdout)
            self.assertIn("original instrumentation verdict remains failed", result.stdout)
            self.assertNotIn("All initially failing instrumentation classes passed their targeted retry.", result.stdout)


if __name__ == "__main__":
    unittest.main(verbosity=2)
