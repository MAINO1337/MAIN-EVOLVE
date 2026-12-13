# MAINO EVOLVE Architecture

## Current components
- Compose dashboard and Automation Studio.
- Room-backed observation, workflow, and genome repositories.
- User-controlled foreground service for local network, battery, power, and display observation, plus optional package-level app awareness gated by Android Usage Access.
- Offline pattern detection, opportunity generation, and genome evolution.
- Typed AutomationFlow graph with block IDs, connectors, variables, constraints, and source-format metadata.
- JSON codec and legacy line-list migration.
- MacroDroid-inspired trigger/action/constraint interchange adapter.
- Automate .flo binary signature/header recognition and opaque-source preservation.
- Shizuku permission-state bridge and allow-listed diagnostic process runner.
- Virtual-only AutomationFlowSimulator.

## Flow execution safety
The simulator starts from a trigger, traverses graph connectors, evaluates supported virtual conditions, applies variable/log changes only to an in-memory state, and enforces a step budget. It does not invoke Android services, launch apps, send messages, make HTTP requests, or execute shell commands. External action nodes stop simulation with an explicit blocked reason.

## Import/export
MAINO native flows use versioned JSON. Legacy line-based workflow drafts are migrated into native nodes when opened.
MacroDroid-inspired interchange JSON maps a trigger, action array, and constraint array to the same graph. It is not the MacroDroid proprietary encrypted full-backup format.
LlamaLab .flo uses a binary object graph with versioned block serialization and object back-references. The current reader validates the file signature and header, then preserves original bytes as an opaque attachment. Full block decoding requires a per-block registry and real Automate import validation; unsupported blocks must not be dropped or guessed.

## Shizuku and terminal
The app declares the Shizuku provider and checks binder availability and permission state. The read-only diagnostic terminal requests Shizuku permission only after a user action and passes commands through an exact allow-list. A separate Rish path can install a shell script and DEX into app-private storage, then run user-entered commands after a per-command confirmation. Rish execution has a 15-second timeout and a 12,000-character output cap; it is not restricted to the diagnostic allow-list and can perform actions allowed by the current Shizuku privilege level. Current Rish file checks validate basic script/DEX structure, not cryptographic authenticity; only trusted official distribution files should be installed. UserService migration and real-device compatibility tests remain outstanding. Shizuku ADB privilege is not root and cannot access arbitrary app-private data.

## Outstanding work before release
- Complete Automate .flo reader/writer with verified block registry and real-app fixture tests.
- MacroDroid native backup compatibility, subject to documented format and licensing constraints.
- Interactive Rish setup/import and Shizuku UserService integration.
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


## Autonomous Copilot foundation (December 2026)
- The Copilot home panel uses an indigo/purple gradient, translucent cards, a softly pulsing orb, compact state indicators, and quick actions. Learning details, terminal tools, workflow lab, and activity history are collapsed behind short navigation controls.
- The central Copilot authorization policy blocks disabled capabilities, checks capability permissions, and requires explicit action approval for confirmation-required or destructive operations.
- The phone optimizer reads battery percentage, charging state, power-save mode, and available/total storage. Each recommendation category has a persistent enable switch. Protected settings are opened in Android Settings; the app does not claim to silently modify restricted settings.
- The first direct optimizer action is adaptive screen timeout: 60 seconds normally and 30 seconds when battery is at or below 20% while unplugged. It is off until the user enables automatic mode, requires Android Modify System Settings access, and verifies the written value.
- Optional app awareness queries Android UsageStats events every 30 seconds while the user-enabled foreground observer is running. It stores package-level foreground transitions only, excludes EVOLVE itself, and remains disabled until Usage Access is granted.
- The storage audit reads media visible through scoped MediaStore permissions and can recursively inspect a folder explicitly selected through the Storage Access Framework. It streams SHA-256 hashes (bounded to 2 GiB per item), groups exact-content matches only, and builds cleanup plans that preserve a chosen original. MediaStore duplicate removal is delegated to Android's system approval UI on Android 11+; selected-folder provider deletion is not yet implemented. Google Drive and Google Photos remain separate OAuth/API integrations and are not represented as scanned until those connections exist.
- The terminal includes a one-tap read-only diagnostic suite. It does not inject arbitrary scripts or mutate device settings. Rish remains a separate privileged command path with a per-command confirmation.


## Smart Maps foundation (December 2026)
- MapLibre Native Android OpenGL 13.8.0 renders an in-app vector basemap using the OpenFreeMap dark style. The surrounding Compose controls use the EVOLVE indigo/lavender/mint glass theme.
- The app configures a named User-Agent and a shared OkHttp dispatcher capped at four concurrent requests for OpenFreeMap.
- User-initiated offline map area downloads use MapLibre OfflineManager, with a 3,000-tile and 50 MiB per-region stop guard plus a 30,000-tile aggregate device cap. Saved regions can be listed and removed. The download is bounded to the current visible map viewport and zoom levels 9–15.
- OpenFreeMap permits offline downloads only within its published constraints: at most 3,000 tiles and 50 MB per download, no more than four parallel requests, and an identifying User-Agent. The OpenStreetMap Foundation standard tile server is not used for offline prefetching.
- The map screen can hand off a destination to Google Maps or Waze. This is an external navigation hand-off, not an in-app turn-by-turn routing engine.
- A provider-neutral traffic fusion engine validates timestamps and confidence, discards stale observations, deduplicates reports per provider, and combines source severity. Google Maps and Waze are represented as hand-off providers only; they are not treated as public in-app traffic APIs. TomTom/HERE or another licensed feed still needs credentials and a concrete adapter before any live traffic is displayed.
- SmartRouteAdvisor emits explicit offline/live-traffic/location-permission caveats so the Copilot cannot claim traffic-aware navigation without current data.

## Autonomous Handbook and action ledger (December 2026)
- Room schema v4 adds an autonomous action ledger with bounded recent history and explicit RUNNING / COMPLETE / FAILED / CANCELLED / AWAITING_APPROVAL states.
- The adaptive screen-timeout optimizer records its start and verified completion/failure in the ledger.
- The handbook lists saved automation graphs and autonomous action history. Saved flows can be opened directly in Automation Studio, edited, and saved; deletion requires confirmation. Action history entries can be removed independently.
- Each automation node receives a compact visual action preview in the handbook and editor, generated from the node type and configuration. These are not screenshots of a third-party app's actual runtime screen. Capturing real app screens during execution requires a separate user-authorized accessibility or screen-capture capability and remains outstanding.
- Automation Studio currently offers parameter editing, block addition/removal, and connection editing. A simplified full set of node-specific controls, ordering tools, and action snapshot capture still requires development and verification.

## Remaining autonomous Copilot work
- Connect optimizer recommendation actions to verified, reversible Android operations where public APIs allow them; protected/OEM-only settings must continue through system UI.
- Add storage scan progress/cancellation, robust SAF deletion with provider-specific consent, large-library performance controls, and an audit/undo ledger.
- Implement Google Drive and Google Photos OAuth, scope review, quota handling, duplicate analysis, trash/restore, and final delete confirmation.
- Expand terminal recipes with device/API/privilege compatibility, dry-run, rollback and post-action verification; add one-tap batches only for explicitly approved safe recipes.
- Add an autonomous scheduler/decision loop that can only dispatch policy-approved actions and verifies their effects. Background execution remains subject to Android and HONOR power-management limits.
