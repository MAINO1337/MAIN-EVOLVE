# Automate This — autonomous habit discovery foundation

Automate This is not intended to be a one-off screen recorder. It is the first interaction-learning component of MAINO EVOLVE's Autonomous AI Control loop.

## Intended behaviour
1. After the user enables observation and required Android capabilities, MAINO EVOLVE observes permitted interaction and device-context signals in the background.
2. The learner correlates repeated app transitions, structural UI events, timing, network/power/battery context, and prior outcomes.
3. It discovers candidate recurring tasks without requiring the user to start a demonstration or name the task.
4. It separates observed facts from inferred purpose, recurrence, and trigger hypotheses.
5. It proactively presents a candidate in Automation Opportunities, including evidence, sample count, confidence, estimated recurrence, proposed trigger/conditions/actions, required permissions, and risks.
6. The user can inspect, edit, approve, reject, snooze, or request more observation.
7. Approval creates a versioned automation proposal. It becomes eligible for autonomous execution only after its action mappings are supported, permissions are present, and the user approves its scope.
8. Execution outcomes feed the learner so it can assess reliability and recommend changes.

A manually started demonstration remains an optional way to teach a task, not a prerequisite for discovering habits.

## Current implementation
- The user can start and stop an explicit observation session.
- An Android AccessibilityService can capture selected structural events after the user enables it in Android Settings.
- A separate off-by-default passive recurrence option can collect app package, event type, UI class, resource ID, and timestamp.
- Passive matching compares later structural event sequences with saved demonstrations. It tolerates up to two unrelated events between demonstrated steps, requires no more than 30 seconds between matched steps, and requires the newest event to match the final step.
- Purpose inference uses resource-ID clues and returns a hypothesis with a confidence estimate.
- Review can create a local flow draft.

## Important current limitations
- Passive observation is not yet a complete background habit-learning engine. It has limited signals, no robust multi-signal task model, and no reliable context-aware schedule prediction.
- Current purpose inference is heuristic. It cannot establish why a user performed an action from structural metadata alone.
- Passive matches are recurrence evidence, not proof of task identity or intent.
- The current review draft is REVIEW_ONLY_NOT_EXECUTABLE; action nodes are not live device actions.
- There is no autonomous execution runtime or automatic UI replay in this component yet.
- Accessibility delivery can be restricted by apps, WebViews, system screens, and protected surfaces.

## Privacy and control
- Observation is opt-in and visibly controlled.
- The user must manually enable accessibility access in Android Settings.
- The service records structural metadata only; it does not read node text, typed values, passwords, clipboard data, screenshots, or message contents.
- Passive storage is bounded to 1,000 events, with a configurable 1–30 day retention window (default 7 days).
- Turning passive learning off stops new capture. The user can separately delete passive history and fingerprints.
- Data remains in app-private local storage.

## Next engineering requirements
1. Unify accessibility, network, battery, power, screen, time, and automation-outcome signals in a typed event stream.
2. Add background lifecycle management with clear foreground-service disclosure where Android requires it, plus reboot/process recovery where supported.
3. Replace single-sequence matching with multi-signal recurrence clustering, temporal features, context association, false-positive suppression, and confidence calibration.
4. Maintain evidence and inference separately so the UI can explain exactly why an opportunity was raised.
5. Generate and rank candidate automation proposals proactively, even without a manual demonstration.
6. Build the Automation Opportunities inbox and feedback loop.
7. Map only supported observed steps to declared action adapters; leave unknown steps unresolved.
8. Add the approved runtime, permission checks, audit history, pause/disable/revoke, cancellation, timeout, and recovery before any proposal can execute.
9. Feed execution outcomes and user corrections back into learning without silently expanding an automation's scope.

See AUTONOMOUS_AI_CONTROL.md for complete product requirements and release gates.