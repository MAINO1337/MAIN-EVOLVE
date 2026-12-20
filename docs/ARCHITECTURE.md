# MAINO EVOLVE Architecture

## Current components
- Compose dashboard and Automation Studio.
- Room-backed observation, workflow, and genome repositories.
- User-controlled foreground service for local network, battery, power, and display observation.
- Offline pattern detection, opportunity generation, and genome evolution.
- Typed AutomationFlow graph with block IDs, connectors, variables, constraints, and source-format metadata.
- JSON codec and legacy line-list migration.
- MacroDroid-inspired trigger/action/constraint interchange adapter.
- Bounded version-114 Automate .flo decoder for a verified block subset; unknown layouts are rejected and original source bytes are retained for lossless source preservation.
- Shizuku permission-state bridge and allow-listed diagnostic process runner.
- Virtual-only AutomationFlowSimulator.

## Flow execution safety
The simulator starts from a trigger, traverses graph connectors, evaluates supported virtual conditions, applies variable/log changes only to an in-memory state, and enforces a step budget. It does not invoke Android services, launch apps, send messages, make HTTP requests, or execute shell commands. External action nodes stop simulation with an explicit blocked reason.

## Durable automatic execution admission
The WorkManager worker uses the existing Room-backed execution history to enforce a persistent automatic-trigger loop guard. In a single Room transaction it counts recent non-manual attempts and inserts a reservation, preventing concurrent workers from admitting the same burst independently. The current policy permits at most three automatic attempts per workflow and six across the device in a rolling 15-second window. Explicit manual runs are not included in automatic-trigger throttling. Throttled attempts are persisted as `THROTTLED`, excluded from subsequent counts, and surfaced separately in the dashboard execution history. This admission guard does not enable live device actions: the independent release gate still blocks real execution pending instrumentation, permission and target-device acceptance.

## Import/export
MAINO native flows use versioned JSON. Legacy line-based workflow drafts are migrated into native nodes when opened.
MacroDroid-inspired interchange JSON maps a trigger, action array, and constraint array to the same graph. It is not the MacroDroid proprietary encrypted full-backup format.
LlamaLab .flo uses a binary object graph with versioned block serialization and object back-references. The current reader validates the file signature and header, then preserves original bytes as an opaque attachment. Full block decoding requires a per-block registry and real Automate import validation; unsupported blocks must not be dropped or guessed.

## Time-of-day scheduling\n`TIME_OF_DAY` nodes support DAILY, WEEKDAYS, WEEKENDS, CUSTOM day lists and ONCE. The next local occurrence is calculated using an adapted NexFlow algorithm. ONCE timestamps are stamped at explicit approval and preserved when the editor saves an unchanged trigger. WorkManager owns durable execution and the worker revalidates the persisted approval before scheduling the next occurrence. Revoking approval or editing the flow cancels scheduled work. WorkManager is not an exact-alarm API; Android Doze and OEM power controls can delay execution.\n\n## Shizuku and terminal
The app declares the Shizuku provider and checks binder availability and permission state. The read-only diagnostic terminal requests Shizuku permission only after a user action and passes commands through an exact allow-list. A separate Rish path can install a shell script and DEX into app-private storage, then run user-entered commands after a per-command confirmation. Rish execution has a 15-second timeout and a 12,000-character output cap; it is not restricted to the diagnostic allow-list and can perform actions allowed by the current Shizuku privilege level. Current Rish file checks validate basic script/DEX structure, not cryptographic authenticity; only trusted official distribution files should be installed. UserService migration and real-device compatibility tests remain outstanding. Shizuku ADB privilege is not root and cannot access arbitrary app-private data.

## Outstanding work before release
- Complete Automate .flo reader/writer with verified block registry and real-app fixture tests.
- Expand MacroDroid import coverage for additional triggers/actions/constraints and add full round-trip export only after format and licence review.
- Interactive Rish setup/import and Shizuku UserService integration.
- Canvas grouping, clipboard, auto-layout, 100+ node performance tests, Compose UI instrumentation, and expanded branch/loop authoring affordances.
- Real action adapters with explicit per-action consent, Android permission checks, audit logs, cancellation, and rollback where possible.
- HONOR GFY-LX2 validation of the user-enabled special-use foreground observation service, notification controls, Doze behavior, and OEM battery restrictions. The special-use subtype requires Play Console review if distributed through Google Play.
- Full device compatibility testing on HONOR GFY-LX2 / Android 14, battery and lifecycle tests, accessibility and performance profiling.
- Expand unit, instrumentation, import round-trip, and real-device tests.
- Release signing, packaging, and APK generation only after feature freeze and passing verification.

## Event sequence learning guardrails
Sequence mining sorts locally stored events by timestamp and only pairs adjacent signals within a configurable time window (30 minutes by default). This avoids inventing a causal relationship between unrelated events separated by long periods with no recorded signal. The window is a task-adjacency heuristic, not a prediction that the user intends an automation. Repeated patterns remain reviewable draft suggestions; they do not execute. Recurrence prediction and intent inference require separate evidence and confidence calibration.

## Automate This: offline learning pipeline
The first learning pipeline now combines two separate evidence streams:

- Sequence evidence: adjacent events are paired only when their timestamps are within the configured task-adjacency window (30 minutes by default).
- Recurrence evidence: repeated events of the same type are analysed using the median interval and median absolute deviation. At least three distinct, valid observations are required; intervals outside the configured one-minute to 90-day bounds are excluded.

The pipeline returns a report containing analysed-event count, recurring sequences, recurrence estimates, and safe draft opportunities. Confidence is a conservative heuristic, not a calibrated probability. The predicted next timestamp is informational only: no alarm, schedule, background action, or device change is created. Draft opportunities remain non-executing and require later review.

## Automate This: task-session reconstruction
The learning report also groups supported local signals into short temporal sessions. Events are ordered by timestamp and a new session begins only when the idle gap exceeds 15 minutes by default. Sessions retain their event types and a deterministic context fingerprint built only from an explicit allow-list (source, Wi-Fi, validated-network state, charging state, and coarse battery band). Unknown attributes are ignored. This grouping is a temporal heuristic, not proof of user intent; it does not infer a task's purpose or trigger an automation. The observers now run inside a user-enabled Android foreground service with a persistent notification and a Stop action. This keeps the process eligible for ongoing observation but does not guarantee survival against force-stop, OEM task killing, or device-specific battery controls. The service uses Android 14 specialUse because no standard foreground-service category accurately describes local device-state observation; Google Play distribution requires review of the declared subtype.
The dashboard now analyses a bounded window of up to 5,000 persisted events, separately from the 100-event recent-activity display. Analysis runs on a background dispatcher rather than the Compose UI thread. Session counts, coarse context fingerprints, and recurrence estimates are informational outputs; they do not establish intent or activate workflows.

## Automate This: evidence-based activity inference
The learning report now derives conservative activity classes from paired event transitions: screen interaction (screen on/off), network transition (network available/lost), and power-state transition (external power connected/disconnected). A class is emitted only when both distinct transition types are present in the same reconstructed session. The heuristic evidence score is capped at 0.85 and is not a calibrated probability. These labels describe observable device activity only; user purpose, motivation, app-level task, and intent remain unknown. No activity hypothesis triggers or executes a workflow.

## Automate This: recurring task-shape analysis
Separate reconstructed sessions are now grouped by their normalized event-type signature. A recurrence candidate requires at least three sessions and at least two valid consecutive intervals; the latest interval must also be within the configured 1-minute to 90-day range. Median interval, median absolute deviation, a conservative capped heuristic evidence score, and a next-occurrence estimate are recorded. Context fingerprints are shown as supporting context only and are not treated as proof of purpose. The estimate is informational and does not schedule or execute an automation.
