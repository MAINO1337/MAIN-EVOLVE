# MAINO EVOLVE — Development batches 1–5

This record tracks the first five development batches on the preservation-first development branch chain.

## Batch 1 — Event persistence integrity
- Added injectable clock and ID factory to the event repository for deterministic behaviour.
- Validate required event fields before persistence.
- Bound event type, source, summary and attribute payload sizes.
- Clamp retention to 1–365 days and guard early-clock cutoff underflow.
- Added focused repository boundary tests using an in-memory DAO fake.

## Batch 2 — Automation graph input hardening
- Bound flow names, node IDs, node titles, block configuration, variables and constraint sizes.
- Added explicit validation issue codes so the editor/import UI can report malformed metadata.
- Added boundary and oversized-input tests.
- Existing .flo opaque-block preservation remains unchanged.

## Batch 3 — Simulator state guards
- Reject invalid battery percentages, oversized Wi-Fi identifiers, excessive virtual variables and invalid log counters before simulation.
- Bound the simulator step budget to 1–5,000 steps.
- Added tests for invalid virtual state and constructor limits.
- Simulator remains in-memory only; no device action execution was introduced.

## Batch 4 — Import resource safety
- Added a dedicated 2 MB JSON import limit inside the overall 5 MB file limit.
- Decode UTF-8 with malformed/unmappable input set to REPORT instead of silently replacing invalid bytes.
- Added malformed UTF-8 and JSON-size tests.
- Genuine .flo payloads continue to be preserved byte-for-byte as Base64; full Automate graph decoding is not claimed.

## Batch 5 — Learning analysis bounds
- Limit one learning analysis call to the 5,000-event bounded history.
- Reject invalid sequence and recurrence tuning before analysis.
- Added tests for oversized input and invalid analysis parameters.
- Analysis remains local and produces hypotheses/draft opportunities only; it does not infer a user's intent as fact or execute actions.

## Verification status
- Automated test suites were deliberately not run during these five batches, in accordance with the project's five-batch cadence.
- The new tests are authored but are NOT yet verified as passing.
- Next step is the dedicated repair/verification session: run the full CI workflow, inspect every failed job and log, repair only test/build/lint/instrumentation/compatibility/integration defects, then rerun until required checks pass.
- No APK release or device-compatibility claim is made by this record.
