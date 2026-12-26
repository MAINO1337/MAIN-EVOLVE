#!/usr/bin/env python3
"""Fast regression tests for the CI Gradle watchdog."""
import signal
import subprocess
import sys
import unittest
from pathlib import Path

WATCHDOG = Path(__file__).with_name("gradle_inactivity_watchdog.py")


def command(*args: str, inactivity: float = 5, per_test: float = 5, runtime: float = 10) -> list[str]:
    return [
        sys.executable, str(WATCHDOG),
        "--inactivity-seconds", str(inactivity),
        "--per-test-seconds", str(per_test),
        "--max-runtime-seconds", str(runtime),
        "--terminate-grace-seconds", "0.2",
        "--", sys.executable, "-c", *args,
    ]


class GradleWatchdogTests(unittest.TestCase):
    def test_success_streams_output_and_exits_zero(self) -> None:
        result = subprocess.run(
            command("print('TEST_OUTPUT_OK', flush=True)"),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("TEST_OUTPUT_OK", result.stdout)

    def test_child_failure_is_preserved(self) -> None:
        result = subprocess.run(
            command("raise SystemExit(7)"),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 7)
        self.assertIn("WATCHDOG_GRADLE_FAILURE", result.stdout)

    def test_idle_process_times_out_before_a_test_starts(self) -> None:
        result = subprocess.run(
            command("import time; time.sleep(4)", inactivity=0.6, runtime=8),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 124)
        self.assertIn("WATCHDOG_INACTIVITY_TIMEOUT", result.stdout)

    def test_active_test_is_not_killed_by_idle_timeout(self) -> None:
        code = (
            "import time; "
            "print('sample.Test > longTest STARTED', flush=True); "
            "time.sleep(1.2); "
            "print('sample.Test > longTest PASSED', flush=True)"
        )
        result = subprocess.run(
            command(code, inactivity=0.6, per_test=2, runtime=5),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("TEST_PROGRESS: started sample.Test > longTest", result.stdout)
        self.assertIn("TEST_PROGRESS: passed sample.Test > longTest", result.stdout)

    def test_progress_arriving_near_idle_deadline_is_consumed_before_timeout(self) -> None:
        # Simulate a loaded runner: the child starts slowly and its first JUnit
        # STARTED event arrives just after the nominal idle threshold.
        code = (
            "import time; "
            "time.sleep(0.7); "
            "print('sample.Test > boundaryTest STARTED', flush=True); "
            "time.sleep(0.2); "
            "print('sample.Test > boundaryTest PASSED', flush=True)"
        )
        result = subprocess.run(
            command(code, inactivity=0.5, per_test=2, runtime=5),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("TEST_PROGRESS: started sample.Test > boundaryTest", result.stdout)
        self.assertIn("TEST_PROGRESS: passed sample.Test > boundaryTest", result.stdout)

    def test_gradle_task_event_does_not_count_as_active_junit_test(self) -> None:
        code = "import time; print('> Task :app:compileDebugKotlin STARTED', flush=True); time.sleep(4)"
        result = subprocess.run(
            command(code, inactivity=0.6, per_test=2, runtime=8),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 124)
        self.assertIn("WATCHDOG_INACTIVITY_TIMEOUT", result.stdout)
        self.assertNotIn("WATCHDOG_TEST_TIMEOUT", result.stdout)

    def test_active_test_has_its_own_timeout(self) -> None:
        code = "import time; print('sample.Test > stuck STARTED', flush=True); time.sleep(4)"
        result = subprocess.run(
            command(code, inactivity=0.5, per_test=0.7, runtime=8),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 124)
        self.assertIn("WATCHDOG_TEST_TIMEOUT", result.stdout)

    def test_absolute_runtime_limit_applies_despite_output(self) -> None:
        code = "import time\nfor _ in range(30):\n print('heartbeat', flush=True)\n time.sleep(0.1)"
        result = subprocess.run(
            command(code, inactivity=2, per_test=5, runtime=0.7),
            capture_output=True, text=True, timeout=5,
        )
        self.assertEqual(result.returncode, 124)
        self.assertIn("WATCHDOG_RUNTIME_TIMEOUT", result.stdout)

    def test_runner_signal_is_classified_as_cancellation(self) -> None:
        process = subprocess.Popen(
            command("import time; time.sleep(10)"),
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        try:
            self.assertIsNotNone(process.stdout)
            ready = process.stdout.readline()
            self.assertIn("WATCHDOG_STARTED", ready)
            process.send_signal(signal.SIGTERM)
            remainder, _ = process.communicate(timeout=5)
            output = ready + remainder
            self.assertEqual(process.returncode, 143, output)
            self.assertIn("WATCHDOG_EXTERNAL_CANCELLATION", output)
            self.assertNotIn("WATCHDOG_INACTIVITY_TIMEOUT", output)
        finally:
            if process.poll() is None:
                process.kill()
                process.wait()


if __name__ == "__main__":
    unittest.main(verbosity=2)
