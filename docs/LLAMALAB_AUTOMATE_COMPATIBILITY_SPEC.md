# LlamaLab Automate compatibility research baseline

Status: research baseline, not a claim of complete block coverage.
Primary catalogue: https://llamalab.com/automate/doc/block/index.html
Research date: 2026-12-18
Target implementation: MAINO EVOLVE

## Scope and evidence rules

This document records semantics verified from official LlamaLab block pages. A catalogue entry is not implemented merely because a similarly named MAINO block exists. Verify inputs, outputs, connector outcomes, wait/proceed semantics, permissions, Android restrictions, and runtime behavior. Unknown .flo structures must be preserved or rejected explicitly, never silently discarded.

## Verified block semantics

### Flow lifecycle and fibers

- **Flow beginning** — special starting point; creates a new fiber and proceeds immediately; has no incoming IN connection. Options include title, hidden, and parallel launch. Outputs include payload and deprecated fiber URI; current values include flow URI. Source: https://llamalab.com/automate/doc/block/flow_beginning.html
- **Failure catch** — catches failures in subsequent blocks in the current fiber, routes through FAIL up to a retry limit (default 3), exposes retry count, failed block ID, failure type, and failure message. Does not catch failures in child fibers created by Fork. Retry count resets when entered through IN. FAIL must not route directly back to the failing block or IN. Source: https://llamalab.com/automate/doc/block/failure_catch.html
- **Fiber stop** — stops a different fiber identified by Fiber URI; does not stop the current fiber. Fiber URI is produced by Fork or Flow start. Current fiber ends at an unconnected outcome. Source: https://llamalab.com/automate/doc/block/fiber_stop.html
- **Subroutine, Fork, Flow start, Flow stop, Fiber stopped, Go to, Label** — catalogue entries requiring individual schema/semantics research before claiming compatibility. Catalogue: https://llamalab.com/automate/doc/block/index.html

### Wi-Fi and connectivity

- **Wi-Fi network connect** — decision block. Proceed Immediately attempts connection without pausing the fiber; When connected pauses until connected or failed. NO path is used if configuring/connecting fails. Empty/null SSID and BSSID means reconnect to any available network; Android chooses configured enabled network with strongest signal. Exclusive can disable other networks. Since Android 10, connection may fail unless Automate initially added/configured the network; documentation says this feature is not officially supported since Android 10. Source: https://llamalab.com/automate/doc/block/wifi_network_connect.html
- **Wi-Fi network connected** — decision block. Immediately checks current state; When changed waits for connected/disconnected transition. Empty/null SSID and BSSID matches any network. Outputs include SSID, BSSID, theoretical link speed, frequency, security (Android 9 and older), and IP address. Location setting may be required on Android 6+. Source: https://llamalab.com/automate/doc/block/wifi_network_connected.html
- **Wi-Fi set state** — action enables/disables Wi-Fi and proceeds immediately. Cannot enable Wi-Fi exclusively while airplane mode is active. Android 10+ requires Automate legacy extension; may not work on Chinese-brand devices. Documented alternatives include privileged shell, ADB shell, or superuser command svc wifi enable/disable. Not officially supported since Android 10. Source: https://llamalab.com/automate/doc/block/wifi_set_state.html

### Delays and timing

- **Delay** — pauses the current fiber for a duration in seconds. Inexact mode may batch alarms for battery savings; Exact aims for best accuracy. Expression mode permits fractional seconds. Documentation notes timing inaccuracy on Android 6–11 (up to 15 minutes) and says Android 12+ should not require the timing workaround. Wake-up is configurable. Source: https://llamalab.com/automate/doc/block/delay.html

### Notifications

- **Notification posted** is present in the Interface catalogue, alongside Notification interact/action/cancel/show/snooze. Its detailed semantics still require a dedicated page audit; do not equate a package/category arrival event with full Automate notification matching or interaction support. Catalogue: https://llamalab.com/automate/doc/block/index.html

### File and storage

- **File exists** — decision checks whether a file/directory exists on external storage. Immediately checks current state; When changed waits for create/delete. When changed has parent-directory and secondary-storage caveats on older Android. Outputs type (1=file, 2=directory), size, and last-modified Unix timestamp. Source: https://llamalab.com/automate/doc/block/file_exists.html
- **File read text** — action pauses until a text file is loaded; file path and charset are inputs; output is text content. Large files may affect performance when included in the fiber's internal database representation. Source: https://llamalab.com/automate/doc/block/file_read.html
- **File make directory** — action creates a directory on external storage, pauses until created, creates missing parent directories, and does nothing if directory already exists. Source: https://llamalab.com/automate/doc/block/file_make_directory.html

## Catalogue coverage inventory

The official catalogue groups blocks into Apps; Battery & power; Camera & sound; Concurrency; Connectivity; Content; Date & time; File & storage; Flow; General; Interface; Location; Messaging; Sensor; Settings; Telephony. It also marks deprecated entries (for example Network connected and Network type). Deprecated blocks must remain distinguishable from current blocks during import and migration. Catalogue: https://llamalab.com/automate/doc/block/index.html

## Required MAINO EVOLVE compatibility model

For each block definition, maintain:
1. Stable source block identifier(s) and supported Automate format versions.
2. Input schema with exact types, defaults, expression-capable fields and null semantics.
3. Output variable schema and value types.
4. Connector/outcome schema (including IN, OK, YES, NO, NEW, FAIL and block-specific outcomes).
5. Fiber behavior: immediate, wait-until-event, delay, child-fiber, or termination.
6. Failure semantics and retry behavior.
7. Required Android permissions, special access, extension, Shizuku/ADB/root capability, and OS/OEM restrictions.
8. Native implementation status: exact, partial, simulated-only, unsupported, or unknown.
9. Import/export codec support and round-trip fixtures.
10. Unit, integration, and device-compatibility tests.

## Runtime implications

- Runtime must model independent fibers and per-fiber state; child-fiber failures must not be incorrectly caught by a parent's Failure catch.
- Decision blocks need distinct immediate-check and wait-for-change modes.
- Actions that pause until completion must suspend/resume the fiber rather than block the main thread.
- Every decision outcome must map to its own connector; do not flatten YES/NO/FAIL into generic NEXT.
- Wi-Fi association, IP connectivity, internet validation, and captive-portal authentication are distinct states. Wi-Fi connected alone does not prove authenticated internet access.
- Privileged operations need capability checks and explicit fallback/error paths. Android 10+ Wi-Fi restrictions must be surfaced rather than hidden.
- Scheduling must preserve exact/inexact intent and Android-version timing caveats; WorkManager periodic scheduling is not automatically semantically equivalent to Automate Delay or event-wait blocks.

## Current repository audit observations (development/native-capability-registry)

- The .flo decoder describes itself as a verified subset for Automate version 114 and rejects unknown statement block IDs rather than guessing. It is not a complete decoder or writer.
- The notification listener records package/category metadata only. This is privacy-preserving but is not yet full Notification posted/interact parity.
- WorkflowEventRouter supports a limited explicit set of event types and selects a single TRIGGER node. This is not yet a general multi-trigger/fiber runtime.
- WorkflowScheduler uses WorkManager for one-shot, periodic, and daily work. Its worker currently passes liveExecutionEnabled=false to the admission gate; real Android execution remains intentionally disabled pending verification. Do not remove this guard to make a demo appear functional.
- The compatibility baseline must be expanded before declaring Automate clone parity.

## Acceptance gates

- No unsupported block silently dropped.
- Import reports exact supported/partial/opaque counts and actionable reasons.
- Connector graph validation checks dangling references, duplicate IDs, invalid outcomes, unreachable nodes, and cycles where relevant.
- Expression parser preserves source and rejects unsupported constructs explicitly.
- Round-trip export is only claimed for verified formats and fixtures. Do not reuse stale original bytes after graph edits.
- Runtime tests cover fibers, waits, cancellation, retries, variable isolation, child-fiber behavior, and event resumption.
- Android actions remain disabled until permission, capability, safety, and device verification gates pass.