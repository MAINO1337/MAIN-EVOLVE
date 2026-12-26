#!/usr/bin/env python3
"""Run a child process with inactivity and absolute-runtime safeguards.

Child stdout/stderr is streamed unchanged. Watchdog warnings do not reset the
inactivity clock; only output from the child does.
"""
from __future__ import annotations

import argparse
import os
import select
import signal
import subprocess
import sys
import time


def record_failure_kind(kind: str) -> None:
    output_path = os.environ.get("GITHUB_OUTPUT")
    if output_path:
        with open(output_path, "a", encoding="utf-8") as output:
            output.write(f"failure_kind={kind}\n")


def stop_process_group(child: subprocess.Popen[bytes], grace_seconds: float) -> None:
    # Signal the entire session, not only the Gradle client. The daemon or
    # compiler workers may outlive the immediate child process.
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
    parser.add_argument("--max-runtime-seconds", type=float, default=900)
    parser.add_argument("--terminate-grace-seconds", type=float, default=10)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()

    command = args.command
    if command and command[0] == "--":
        command = command[1:]
    if not command:
        parser.error("a command is required after --")
    if args.inactivity_seconds <= 0 or args.max_runtime_seconds <= 0:
        parser.error("timeout values must be positive")

    child = subprocess.Popen(
        command,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        bufsize=0,
        start_new_session=True,
    )
    started = time.monotonic()
    last_child_output = started
    next_warning = 60.0
    received_signal: list[int] = []

    def handle_signal(signum: int, _frame: object) -> None:
        if received_signal:
            return
        received_signal.append(signum)
        print(
            f"::warning::WATCHDOG_EXTERNAL_CANCELLATION: received signal {signum} from the runner; this is not an inactivity timeout.",
            flush=True,
        )
        stop_process_group(child, args.terminate_grace_seconds)

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)
    print(
        "WATCHDOG_STARTED: inactivity_limit={}s absolute_limit={}s command={!r}".format(
            args.inactivity_seconds, args.max_runtime_seconds, command
        ),
        flush=True,
    )

    assert child.stdout is not None
    while True:
        if received_signal:
            record_failure_kind("external_cancellation")
            return 128 + received_signal[0]

        now = time.monotonic()
        runtime = now - started
        silence = now - last_child_output

        if runtime >= args.max_runtime_seconds:
            print(
                f"::error::WATCHDOG_RUNTIME_TIMEOUT: command exceeded the {args.max_runtime_seconds:.0f}s shard runtime limit.",
                flush=True,
            )
            stop_process_group(child, args.terminate_grace_seconds)
            record_failure_kind("runtime_timeout")
            return 124

        if silence >= args.inactivity_seconds:
            print(
                f"::error::WATCHDOG_INACTIVITY_TIMEOUT: child produced no output for {silence:.0f}s (limit {args.inactivity_seconds:.0f}s).",
                flush=True,
            )
            stop_process_group(child, args.terminate_grace_seconds)
            record_failure_kind("inactivity_timeout")
            return 124

        if silence >= next_warning:
            print(
                f"::warning::WATCHDOG_NO_OUTPUT: no child output for {silence:.0f}s; inactivity timeout in approximately {max(0, args.inactivity_seconds - silence):.0f}s.",
                flush=True,
            )
            next_warning += 60.0

        readable, _, _ = select.select([child.stdout], [], [], 0.5)
        if readable:
            chunk = os.read(child.stdout.fileno(), 8192)
            if chunk:
                last_child_output = time.monotonic()
                next_warning = 60.0
                sys.stdout.buffer.write(chunk)
                sys.stdout.buffer.flush()
            else:
                if received_signal:
                    record_failure_kind("external_cancellation")
                    return 128 + received_signal[0]
                return_code = child.wait()
                if return_code == 0:
                    return 0
                print(
                    f"::error::WATCHDOG_GRADLE_FAILURE: child command exited with status {return_code}.",
                    flush=True,
                )
                record_failure_kind("gradle_failure")
                return return_code


if __name__ == "__main__":
    raise SystemExit(main())
