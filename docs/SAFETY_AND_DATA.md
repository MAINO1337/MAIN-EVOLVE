# Safety and local-data boundaries

## Current observation scope
MAINO EVOLVE records default-network callbacks and selected Android power/display broadcasts while its Activity is active and the observation switch is enabled. Observation stops when the Activity leaves the foreground lifecycle. Events are stored in the app-private Room database.

The current observer does not read location, contacts, messages, call logs, microphone/camera input, notification contents, or other apps' private data. It does not use Accessibility Service, Usage Access, root, Shizuku, VPN, or device-administrator privileges.

## Sandbox policy
WorkflowSafetyGate uses an explicit allow-list for local read-only checks and local event recording. Unknown operations are rejected. Operations that could affect the device or communicate externally are blocked and marked as requiring a future explicit approval path.

SandboxSimulator runs against immutable in-memory state. It has no Android Context or device-action dependency. Passing sandbox validation does not mean an operation can execute; the current build has no workflow executor. Experiment scoring is simulated only.

## Data handling
Observation records are held in an app-private local Room database. No analytics or cloud sync is configured. The observation history is capped at 5,000 records and records older than 30 days are pruned. Workflow drafts remain local until the user deletes them.

## Safeguards required before execution support
- Dedicated data deletion and export controls.
- A persistent status indicator for any background observation.
- Per-workflow permission and impact review.
- Dry-run trace and rollback plan for supported reversible actions.
- Explicit approval immediately before any external side effect.
- Kill switch and auditable execution log.
## Approval is not execution permission
A safety decision may mark an operation as requiring user approval, but that flag is descriptive only. It does not represent a functioning approval dialog, grant Android permissions, or authorize execution. `approvalPathAvailable` remains false until a dedicated approval workflow is implemented and enforced at the execution boundary. `allowedInSandbox` and `executableInCurrentBuild` are independent: an operation admitted for simulation is never thereby executable on the device. Unknown operations remain rejected by default.
## Atomic execution-throttle admission
The in-memory `WorkflowExecutionGuard.authorizeAndRecord` method performs throttle evaluation and history recording under one synchronized admission operation. Callers should prefer this combined method at the final in-process admission boundary rather than separating `canExecute` and `recordExecution`, which would permit a check-then-record race between concurrent callers. This throttle is not durable across process restarts and is not an authorization mechanism; a future runtime must combine persistent limits, explicit approval, permission checks, and the safety gate before performing side effects.
