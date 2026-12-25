# MAINO EVOLVE Architecture

## Current components
- Compose dashboard and Automation Studio.
- Room-backed observation, workflow, and genome repositories.
- User-controlled foreground service for local network, battery, power, and display observation.
- Optional UsageStatsManager observer for foreground app package metadata, gated by Android Usage Access and a separate in-app opt-in.
- Offline pattern detection, opportunity generation, and genome evolution.
- Typed AutomationFlow graph with block IDs, connectors, variables, constraints, and source-format metadata.
- JSON codec and legacy line-list migration.
- MacroDroid-inspired trigger/action/constraint interchange adapter.
- Bounded Automate .flo v114 object-graph reader with a small verified serializer registry, conservative native translator, and original-source preservation.
- Shizuku permission-state bridge and allow-listed diagnostic process runner.\n- Native AIDL Shizuku UserService compatibility engine with explicit Wi-Fi, Bluetooth and selected system-settings operations, bounded shell execution, OEM-aware capability reporting, and post-operation state verification.
- Virtual-only AutomationFlowSimulator.

## Flow execution safety
The simulator starts from a trigger, traverses graph connectors, evaluates supported virtual conditions, applies variable/log changes only to an in-memory state, and enforces a step budget. It does not invoke Android services, launch apps, send messages, make HTTP requests, or execute shell commands. External action nodes stop simulation with an explicit blocked reason.

## Import/export
MAINO native flows use versioned JSON. Legacy line-based workflow drafts are migrated into native nodes when opened.
MacroDroid-inspired interchange JSON maps a trigger, action array, and constraint array to the same graph. It is not the MacroDroid proprietary encrypted full-backup format.
LlamaLab .flo uses a binary object graph with versioned block serialization and object back-references. EVOLVE currently verifies version 114 and parses a limited registry of 13 serializer/object IDs. The native translator maps five supported block types to editable native nodes; unmapped or unsupported content remains opaque, with original source bytes preserved for exact source export. This is not a general .flo writer, and edits to a translated native graph do not update the original binary. Real Automate app validation and broader real-world fixture coverage remain outstanding.

## Shizuku and terminal
The app treats Shizuku as an optional capability provider and checks binder availability and permission state. Core dashboard, observation settings and local workflows remain accessible when Shizuku is unavailable. The read-only diagnostic terminal requests Shizuku permission only after a user action and passes commands through an exact allow-list. A separate Rish path installs a shell script and DEX into app-private storage, then runs user-entered commands after a per-command confirmation. Rish execution has a 15-second timeout and a 12,000-character output cap; it is not restricted to the diagnostic allow-list and can perform actions allowed by the current Shizuku privilege level. Current Rish file checks validate basic script/DEX structure, not cryptographic authenticity; only trusted official distribution files should be installed. The native AIDL UserService is now the execution path for built-in device capabilities and does not require Rish files. Its first implementation covers Wi-Fi toggle attempts (`cmd wifi` then `svc wifi`), Bluetooth toggle (`svc bluetooth`), allow-listed settings reads, and bounded display-setting writes with read-back verification. The privileged process reports its UID, Android release/API, manufacturer/model and SELinux context. Shell UID is not root and cannot access arbitrary app-private data. Device-specific command support and physical-device verification remain outstanding.

## Outstanding work before release
- Expand the partial Automate .flo v114 reader and translator, implement a safe writer only after format semantics are verified, and validate representative fixtures in the real Automate app.
- MacroDroid native backup compatibility, subject to documented format and licensing constraints.
- Add trusted Rish setup/import and cryptographic provenance checks. Extend the native compatibility matrix with package installation through PackageInstaller sessions, network diagnostics/actions, more restricted settings, and OEM-specific fallbacks only after each route is independently verified.
- Full drag/drop canvas, branch editor, loop builder, and runtime scheduling.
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


## Optional app activity context
The app-context observer is disabled by default and is independently gated by Android Usage Access plus an in-app switch. It polls UsageStatsManager every 30 seconds only while the foreground observation service is active. Only external `ACTIVITY_RESUMED` package names are stored; the app's own package, activity class names, screen contents, notifications, keystrokes and messages are excluded. A persisted polling cursor prevents historical backfill after observation is paused, and deterministic event IDs make overlapping reads idempotent. Revoked access is recorded and stops the observer. This metadata can help correlate repeated foreground-app sequences with device-state sessions, but it does not establish task purpose or user intent.


## Learning evidence review
The dashboard includes a deterministic evidence inventory built from valid local event records and the current learning report. It exposes signal totals, reconstructed session count, app-foreground signal count, distinct validated package identifiers, an observation time window, and at most five most frequently observed package identifiers. Invalid timestamps, blank event types, and malformed package attributes are excluded from the evidence summary. Package frequency is not interpreted as task intent and does not authorize automation. The summary is presentation-only and does not change workflow state or execution admission.


### Recurrence trigger-window estimates

`TriggerWindowAdvisor` converts eligible recurrence predictions into bounded review windows. It derives tolerance from the observed interval-deviation ratio, enforces a minimum tolerance, caps the tolerance at 25% of the median interval by default, clamps timestamp arithmetic, and assigns a descriptive confidence band. Predictions with invalid timestamps, fewer than three observations, invalid intervals, or non-finite confidence/deviation values are excluded. These windows are explanatory estimates only: they do not create schedules, start services, or authorize automation. User review and the existing execution safety gates remain mandatory.


### Evidence-gated opportunity review

Inferred automation opportunities retain their source sequence and observed occurrence count. `OpportunityReviewEngine` validates the trigger-to-first-step relationship, confidence range, evidence count, bounded step count/length, and every step against `WorkflowSafetyGate`. Proposals with fewer than three observations or confidence below 0.50 remain in a needs-more-evidence state. Unsupported or side-effecting steps are blocked. Only ready proposals expose the save-as-draft action in the dashboard. Saving persists a local draft for manual editing; it does not approve, schedule, or execute the workflow.

### Editable inferred proposal review

A review-ready opportunity opens an editable proposal dialog before it is persisted. The user can change the draft name and step sequence, but the validator requires a supported trigger, a bounded non-empty step list, an explicit END terminator, and allow-listed sandbox operations. Unsupported and side-effecting steps remain blocked even when manually entered. A successful save creates only a local DRAFT record; it does not approve, schedule, or execute the workflow. The original observation remains evidence for the suggestion, not authorization to perform actions.

### Inferred proposal lifecycle and persistence

Workflow records carry an origin (MANUAL, IMPORTED, or INFERRED), lifecycle status, last-updated timestamp, and nullable review/approval timestamps. Database schema v4 migrates existing records without discarding their content; existing records default to MANUAL and retain their prior status.

Only inferred proposals use the guarded lifecycle: DRAFT → REVIEWED → APPROVED, with archive available from each non-archived state. Transitions are enforced in the repository and atomically compare the expected prior status in Room, preventing stale UI actions from overwriting a concurrent change. Editing a draft revalidates its steps and resets it to DRAFT, clearing previous review and approval timestamps. Archived proposals are terminal.

APPROVED means the user explicitly accepted the proposal as a design. It does not enable execution, scheduling, Shizuku commands, or device permissions. Simulation remains a separate, virtual-only operation. Imported and manual workflows do not receive inferred-proposal review controls.
Evolution seed selection follows the same lifecycle boundary: inferred proposals must reach APPROVED before they can seed a genome; unreviewed proposals and archived workflows are excluded. Manual and imported records are eligible only while in DRAFT. The evolution engine still independently validates each candidate against the sandbox allow-list and structural requirements. This is population experimentation only, not device execution.


### Lossless native graph import/export

The native JSON codec retains each imported node and connector's original JSON payload, including fields not understood by the current editor. Unknown node type identifiers remain opaque and are written back using their original type name rather than being rewritten as a generic block. Typed configuration and variable values, unknown root-level extension values, and constraint payloads are preserved when unchanged. If a known node configuration is edited, only that configuration is rebuilt; unrelated node/vendor metadata remains intact. This is forward-compatible native interchange preservation, not a claim that MAINO EVOLVE can decode or execute unknown blocks.

The BingoNight regression currently exercises a synthetic, complex native graph containing an unknown block type, nested typed configuration, connector metadata, variables, and vendor extensions. It is not an authentic LlamaLab .flo binary fixture. The partial `.flo` reader is implemented separately in stacked PR #25. Its limited registry is not full binary compatibility; no unknown binary structures are guessed, skipped, or discarded.


### Multi-entry workflow graphs

The native graph validator accepts multiple independent trigger nodes. Reachability is evaluated from every trigger root, so valid branches rooted at a secondary trigger are no longer rejected as dead graph data. The virtual simulator selects the entry whose declared event/filter or trigger type matches the supplied event, and rejects unmatched events with the available entry set. This remains virtual-only execution; no real device action is enabled by this change.


### LlamaLab Automate binary import (bounded partial decoder)

The `.flo` reader follows the publicly documented `LAFl` envelope, big-endian version field, zig-zag signed LEB128 values, unsigned LEB128 lengths, and serializer object references. The Android implementation is independently written; it does not embed the Python source or decompiled proprietary app code from the external reverse-engineering project. That public repository currently has no declared GitHub license, so its source files are not vendored or copied. The external research is used as a technical format reference only.

The Android registry currently decodes 13 block serializers for binary format version 114 only:  FlowBeginning (1072), Delay (1046), Kill app (1221), Wi-Fi network connected (1146), Car mode enabled (1201), Show toast (1120), Assign variable (1012), Battery level (1021), Wi-Fi enabled (1147), Set Wi-Fi state (1149), Bluetooth enabled (1155), Set screen brightness (1114), and Append to log (1093), plus the primitive expression wrappers used by those blocks. It resolves serializer object back-references and exposes statement IDs, layout coordinates, supported fields, and branch/next links for inspection. Input size, object count, string length, nesting depth, and varint width are bounded.

Other format versions remain opaque until their serializer field layouts are verified. Unknown object types stop parsing at the exact byte offset. Previously decoded blocks are exposed as a partial inspection result, while the original `.flo` bytes remain stored unchanged. The Automation Studio displays the partial graph and can export the exact original `.flo` file. Partial decoding is not equivalent to full Automate compatibility: unsupported block serializers are not skipped or rewritten, and imported flows are not executable. Additional block types require independently verified field layouts and real Automate acceptance fixtures.
