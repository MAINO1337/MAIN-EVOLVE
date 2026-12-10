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
- A later passive, user-authorized recurrence learner is required to recognise future repetitions without manually starting another demonstration. The current observer captures only during a user-started session.

## Platform requirements and limitations
- The user must manually enable the accessibility service in Android Settings. MAINO EVOLVE cannot grant this permission silently.
- Android may restrict accessibility event delivery for some apps, system screens, WebViews or protected surfaces.
- No text or screenshot capture is implemented. This intentionally limits semantic inference.
- Generated flows are marked `REVIEW_ONLY_NOT_EXECUTABLE` / `NOT_IMPLEMENTED`. There is no UI replay or autonomous live action engine in this phase.
- Capture is local to app-private SharedPreferences and is bounded to 500 UI events per session and 20 prior session fingerprints.
