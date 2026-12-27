#!/usr/bin/env python3
"""Guard Gradle shards without mistaking a long-running test for a hang.

When no JUnit test is active, silence beyond the inactivity threshold is treated
as a stalled Gradle process. While a test is active, a separate per-test limit
applies. A final shard runtime limit is retained as a last-resort safety net.
Child output is streamed unchanged.
"""
from __future__ import annotations

import argparse
import os
import re
import select
import signal
import subprocess
import sys
import time

TEST_EVENT = re.compile(r"(?P<class>(?:[A-Za-z_$][\w$]*\.)+[A-Za-z_$][\w$]*)\s+>\s+(?P<name>.+?)\s+(?P<event>STARTED|PASSED|FAILED|SKIPPED)\s*$")


def record_failure_kind(kind: str) -> None:
    output_path = os.environ.get("GITHUB_OUTPUT")
    if output_path:
        with open(output_path, "a", encoding="utf-8") as output:
            output.write(f"failure_kind={kind}\n")


def stop_process_group(child: subprocess.Popen[bytes], grace_seconds: float) -> None:
    # Gradle can spawn a daemon and compiler workers; terminate the whole session.
    try:
        os.killpg(child.pid, signal.SIGTERM)
    except ProcessLookupError:
        return
    deadline = time.monotonic() + grace_seconds
    while time.monotonic() < deadline:
        time.sleep(min(0.1, max(0.0, deadline - time.monotonic())))
    try:
        os.killpg(child.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    if child.poll() is None:
        child.wait()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inactivity-seconds", type=float, default=300)
    parser.add_argument("--per-test-seconds", type=float, default=3000)
    parser.add_argument("--max-runtime-seconds", type=float, default=3600)
    parser.add_argument("--terminate-grace-seconds", type=float, default=10)
    parser.add_argument("--timer-interval-seconds", type=float, default=60)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()

    command = args.command[1:] if args.command and args.command[0] == "--" else args.command
    if not command:
        parser.error("a command is required after --")
    if min(args.inactivity_seconds, args.per_test_seconds, args.max_runtime_seconds, args.timer_interval_seconds) <= 0:
        parser.error("timeout values must be positive")

    child = subprocess.Popen(
        command,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        bufsize=0,
        start_new_session=True,
    )
    started = time.monotonic()
    last_output = started
    next_warning = 60.0
    next_timer = args.timer_interval_seconds
    active_tests: dict[str, float] = {}
    pending = b""
    received_signal: list[int] = []

    def handle_signal(signum: int, _frame: object) -> None:
        if received_signal:
            return
        received_signal.append(signum)
        print(
            f"::warning::WATCHDOG_EXTERNAL_CANCELLATION: received signal {signum} from GitHub Actions or the runner.",
            flush=True,
        )
        stop_process_group(child, args.terminate_grace_seconds)

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)
    print(
        "WATCHDOG_STARTED: idle_limit={}s per_test_limit={}s shard_limit={}s command={!r}".format(
            args.inactivity_seconds, args.per_test_seconds, args.max_runtime_seconds, command
        ),
        flush=True,
    )

    def consume_lines(data: bytes, now: float) -> None:
        nonlocal pending
        pending += data
        parts = pending.split(b"\n")
        pending = parts.pop()
        for raw in parts:
            line = raw.decode("utf-8", errors="replace").rstrip("\r")
            match = TEST_EVENT.search(line)
            if not match:
                continue
            label = f"{match.group('class')} > {match.group('name')}".strip()
            event = match.group("event")
            if event == "STARTED":
                active_tests[label] = now
                print(f"TEST_PROGRESS: started {label}", flush=True)
            else:
                active_tests.pop(label, None)
                print(f"TEST_PROGRESS: {event.lower()} {label}", flush=True)

    assert child.stdout is not None
    while True:
        if received_signal:
            record_failure_kind("external_cancellation")
            return 128 + received_signal[0]

        now = time.monotonic()
        runtime = now - started
        silence = now - last_output

        if runtime >= args.max_runtime_seconds:
            print(
                f"::error::WATCHDOG_RUNTIME_TIMEOUT: shard exceeded {args.max_runtime_seconds:.0f}s.",
                flush=True,
            )
            stop_process_group(child, args.terminate_grace_seconds)
            record_failure_kind("runtime_timeout")
            return 124

        if active_tests:
            label, test_started = min(active_tests.items(), key=lambda item: item[1])
            test_runtime = now - test_started
            if runtime >= next_timer:
                print(
                    "TEST_TIMER: elapsed={}s test_elapsed={}s test_deadline_in={}s shard_deadline_in={}s active={!r}".format(
                        int(runtime), int(test_runtime), int(max(0, args.per_test_seconds - test_runtime)),
                        int(max(0, args.max_runtime_seconds - runtime)), label
                    ),
                    flush=True,
                )
                next_timer += args.timer_interval_seconds
            if test_runtime >= args.per_test_seconds:
                print(
                    f"::error::WATCHDOG_TEST_TIMEOUT: test {label!r} ran for {test_runtime:.0f}s (limit {args.per_test_seconds:.0f}s).",
                    flush=True,
                )
                stop_process_group(child, args.terminate_grace_seconds)
                record_failure_kind("test_timeout")
                return 124
            if silence >= next_warning:
                print(
                    f"::warning::WATCHDOG_TEST_STILL_RUNNING: {label!r} active for {test_runtime:.0f}s; per-test timeout in approximately {max(0, args.per_test_seconds - test_runtime):.0f}s.",
                    flush=True,
                )
                next_warning += 60.0
        elif runtime >= next_timer:
            print(
                "SHARD_TIMER: elapsed={}s shard_deadline_in={}s idle_deadline_in={}s".format(
                    int(runtime), int(max(0, args.max_runtime_seconds - runtime)),
                    int(max(0, args.inactivity_seconds - silence))
                ),
                flush=True,
            )
            next_timer += args.timer_interval_seconds

        if not active_tests and silence >= args.inactivity_seconds:
            print(
                f"::error::WATCHDOG_INACTIVITY_TIMEOUT: Gradle produced no output and no JUnit test is active for {silence:.0f}s (limit {args.inactivity_seconds:.0f}s).",
                flush=True,
            )
            stop_process_group(child, args.terminate_grace_seconds)
            record_failure_kind("inactivity_timeout")
            return 124
        elif silence >= next_warning:
            print(
                f"::warning::WATCHDOG_NO_OUTPUT: no Gradle output for {silence:.0f}s; idle timeout in approximately {max(0, args.inactivity_seconds - silence):.0f}s.",
                flush=True,
            )
            next_warning += 60.0

        readable, _, _ = select.select([child.stdout], [], [], 0.5)
        if readable:
            chunk = os.read(child.stdout.fileno(), 8192)
            if chunk:
                now = time.monotonic()
                last_output = now
                next_warning = 60.0
                sys.stdout.buffer.write(chunk)
                sys.stdout.buffer.flush()
                consume_lines(chunk, now)
            else:
                if received_signal:
                    record_failure_kind("external_cancellation")
                    return 128 + received_signal[0]
                if pending:
                    consume_lines(b"\n", time.monotonic())
                return_code = child.wait()
                if return_code == 0:
                    return 0
                print(
                    f"::error::WATCHDOG_GRADLE_FAILURE: Gradle exited with status {return_code}.",
                    flush=True,
                )
                record_failure_kind("gradle_failure")
                return return_code


if __name__ == "__main__":
    raise SystemExit(main())
