# Automate This — observation and review

## User experience
1. The user explicitly starts an Automate This session.
2. Android's user-enabled accessibility service observes screen transitions and click events.
3. Only structural metadata is stored: package name, event type, view class and resource ID.
4. The service does not read node text, typed values, passwords, clipboard data, screenshots or message contents.
5. The user ends the session and receives an editable explanation.
6. Confirmation creates a local review-only flow draft. It is not executable until observed steps are mapped to supported actions and a trigger is confirmed.

## Inference rules
- Purpose is a hypothesis derived from semantic view/resource identifiers; unknown identifiers produce an explicit uncertainty statement.
- Confidence is displayed and never treated as proof of intent.
- Recurrence is estimated only from matching task fingerprints across prior demonstrations. One demonstration is insufficient; observed intervals are estimates, not guarantees.
- A separate passive recurrence learner can be explicitly enabled after the user enables Android accessibility access. It records only structural UI metadata and compares later events with saved demonstrations; see the passive-learning section below.

## Platform requirements and limitations
- The user must manually enable the accessibility service in Android Settings. MAINO EVOLVE cannot grant this permission silently.
- Android may restrict accessibility event delivery for some apps, system screens, WebViews or protected surfaces.
- No text or screenshot capture is implemented. This intentionally limits semantic inference.
- Generated flows are marked `REVIEW_ONLY_NOT_EXECUTABLE` / `NOT_IMPLEMENTED`. There is no UI replay or autonomous live action engine in this phase.
- Capture is local to app-private SharedPreferences and is bounded to 500 UI events per session and 20 prior session fingerprints.


## Optional passive recurrence learning

The dashboard includes a separate, off-by-default **Passive recurrence learning** switch. It requires the user to enable the accessibility service in Android Settings and then explicitly opt in inside MAINO EVOLVE. While enabled, the service records only app package names, click/screen event types, UI class names, resource IDs, and timestamps. It does not read node text, typed values, passwords, clipboard contents, screenshots, or message bodies.

Passive metadata is bounded to 1,000 events and expires after the configured retention window (default 7 days; supported range 1–30 days). The dashboard shows the current event count and provides a delete action. Turning the switch off stops new passive capture; it does not delete previously collected metadata. Deletion clears passive observations and demonstration fingerprint history, but leaves saved automation drafts intact.

**Matching limitation:** passive mode compares a saved event sequence with recent events using exact app-package, event-type and UI-control metadata. It tolerates up to two unrelated accessibility events between demonstrated steps, with no more than 30 seconds between matched steps. This can still miss a task if an app changes resource IDs or emits different accessibility events, and can match a coincidentally identical sequence. A match is only a recurrence signal, not proof of purpose. It does not infer a reliable schedule from passive data and never triggers or executes workflows.
