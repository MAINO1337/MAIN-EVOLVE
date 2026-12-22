# Third-party source notices

## NexFlow MacroDroid compatibility

MAINO EVOLVE includes adapted source from [ADSFAaron/NexFlow](https://github.com/ADSFAaron/NexFlow): its MacroDroid export parser, model, option mapper, and best-effort conversion engine.

- License: Apache License 2.0
- Upstream revision: master snapshot `aae91d1a06f273e9dcda2f9f38144c758f93d82d` (2026-12-19)
- Adaptation: parses `.macro` exports and `.mdr` multi-macro backups; converts the supported source subset into MAINO EVOLVE's canonical AutomationFlow; unsupported and disabled source items remain OPAQUE_IMPORTED and are not executed; rejected entries are reported. Duplicate source IDs are disambiguated and existing saved workflows are not overwritten by imports.
- Import/export: adopts NexFlow's Apache-2.0 FlowJsonMapper and OnceTrigger import semantics; .flow files are decoded and schema-validated using the pinned upstream serializer/catalog before a conservative EVOLVE graph mapping. Unsupported actions/conditions remain opaque and the original bytes are preserved.
- Core engine: imports NexFlow's Apache-2.0 pure-Kotlin FlowInterpreter, ActionExecutor contracts, ConditionGate, FlowRunScheduler, run-control/context, expression evaluator, typed flow models and UI automation primitives. EVOLVE now activates the upstream SlidingWindowRateLimiter through a process-shared adapter instance, enforcing the upstream per-flow budgets for calls and HTTP requests across adapter instances; this limiter state is in-memory and resets when the app process restarts. Matching schema-validation, action-policy and serialization source is included. Its checked-in `flow-catalog.json` is bundled as an offline app asset and installed at process startup; the upstream graph/list models remain separate from EVOLVE's canonical AutomationFlow and a strict adapter maps only supported linear constructs.
- UI automation: adopts NexFlow's Apache-2.0 `UiContract`, `UiNodeDriver`, `NodeSelector`, `CoordinateMapper`, `AndroidUiNodeDriver` and `AndroidGestureDispatcher`. EVOLVE adds an approval-aware adapter; snapshots are transient, password/accessibility-sensitive nodes are excluded, ambiguous matches fail closed, and screen text is not logged or persisted.
- Catalog asset: `app/src/main/assets/nexflow/flow-catalog.json` from the same pinned upstream revision.
- Upstream repository: https://github.com/ADSFAaron/NexFlow
- Upstream revision: `aae91d1a06f273e9dcda2f9f38144c758f93d82d`
- Full upstream license: third_party/NexFlow-LICENSE

Original copyright and license notices remain in the imported source files.

## KotlinFlow graph editor

MAINO EVOLVE uses the KotlinFlow Compose graph canvas through `KotlinFlowAutomationCanvas` and `KotlinFlowGraphAdapter`.

- Dependency: `io.github.joaonart:kotlinflow:1.0.1`
- Source: https://github.com/joaonart/KotlinFlow
- License: MIT
- Upstream revision checked: `524c8e336e2b66d2ffa801d4cdebdb0905719c00`
- Integration: the graph canvas is interactive; EVOLVE's `AutomationFlow` remains canonical and editor state is translated through its adapter.

The MIT license is retained in `third_party/KotlinFlow-LICENSE`.

## Shizuku API

MAINO EVOLVE uses the official Shizuku API/provider dependency for user-authorized privileged Android operations.

- Dependencies: `dev.rikka.shizuku:api:13.1.5`, `dev.rikka.shizuku:provider:13.1.5`
- Source: https://github.com/RikkaApps/Shizuku-API
- License: MIT
- Upstream revision checked: `5ab1d6f844ca6d24fff691bdaa3bc44c308ce1ca`

The MIT license is retained in `third_party/Shizuku-API-LICENSE`.

## NexFlow time-trigger scheduling algorithm

MAINO EVOLVE adapts NexFlow's Apache-2.0 `TimeTriggerScheduler.computeNextFireTime` algorithm and `OnceTrigger.stamp` semantics for local-time DAILY, WEEKDAYS, WEEKENDS, CUSTOM and ONCE schedules. EVOLVE retains WorkManager as its durable, OS-managed execution backend and revalidates persisted approval before chaining the next occurrence. One-shot timestamps are stored in the approved graph and preserved across editor saves. WorkManager delivery is not exact-alarm delivery and can be delayed by Android power management. The adapted calculator and stamp behavior are covered by deterministic timezone-based regression tests.


## Cue motion detection

EVOLVE adapts the sensor-trigger approach and pickup-detection algorithm from [Rujul-Rumale/Cue](https://github.com/Rujul-Rumale/Cue), upstream revision `376e4b37274368cd4a3af8194764df0ee19fefa0`. The detector is reimplemented for EVOLVE's bounded event queue and opt-in service lifecycle; the Cue runtime is not vendored. License: MIT, retained in `third_party/Cue-LICENSE`; attribution: `third_party/NOTICE`.
