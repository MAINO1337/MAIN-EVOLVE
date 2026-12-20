# Open-source-first and compatibility policy

## Decision

MAINO EVOLVE follows an open-source-first strategy: reuse mature implementations when their licences permit it, and build independent compatibility adapters when an ecosystem is proprietary or its code cannot be reused. Do not rebuild a suitable, licence-compatible feature without first evaluating integration.

## Source admission gate

Before code or assets enter this repository, record the canonical upstream URL, exact commit/release, copyright holder, licence, material type, files reused or adapted, required notices, transitive licences, Android/toolchain compatibility, security implications and known limitations.

A public repository is not automatically open source. If no licence is declared, treat its code as all-rights-reserved: do not copy, adapt, vendor or redistribute it. Public documentation and observable behaviour may inform independent implementation subject to applicable law and careful provenance.

## Licence rules

- MIT, BSD and Apache-2.0 material may be considered after review. Retain required copyright/licence notices; for Apache-2.0 retain applicable NOTICE material and record modifications.
- GPL, AGPL, LGPL and other copyleft material require a deliberate distribution/linking compliance review before integration. Never silently mix licence obligations into the Android app.
- Code, generated output, datasets, documentation, fonts, icons, logos and other assets may have different rights. A code licence does not automatically license project branding or proprietary assets.
- Attribution is required where applicable, but attribution alone does not grant permission.

## Proprietary ecosystem compatibility

For LlamaLab Automate, MacroDroid and other proprietary products:

- Do not copy or redistribute proprietary source, APK contents, libraries, icons, fonts, strings, branding or protected assets without authorization.
- Do not imply affiliation, endorsement or official certification.
- Implement independent import/export adapters against lawfully usable format and behaviour information.
- Keep unknown or ambiguous imported content intact as opaque data; never silently discard it or map it to a merely similar native action.
- Map an imported action to an executable native action only after verifying arguments, defaults, timing, branches, error behaviour, permissions and side effects.
- Imported workflows remain inert until parsing, validation, capability checks and explicit user approval are complete.

Compatibility claims must name supported source versions and be supported by real fixtures. Synthetic tests establish internal consistency, not compatibility with the original application.

## Canonical MAINO architecture

The MAINO EVOLVE native workflow model is the canonical internal representation. External editors, interpreters and file formats are adapters around it, not alternate sources of truth.

Each adapter documents supported versions, preserved fields, unsupported-feature diagnostics, resource limits, export behaviour, round-trip guarantees and semantic tests. Preserve original payloads and metadata when safe. If an edit cannot be represented without data loss, warn the user and avoid destructive export.

## Automate .flo requirements

- Adapt only identified MIT-licensed AutomateWebBuilder implementation code, retaining its licence and attribution.
- Do not bundle LlamaLab application code, APK contents, proprietary assets or branding unless separately authorized.
- Every generated schema records Automate version, format version, APK digest and generator provenance.
- Decoders enforce bounded input, object count, collection sizes, recursion and output.
- Untouched real .flo files from every claimed version must pass byte-exact round-trip tests before compatibility is claimed.
- Edited exports need separate data-preservation tests.
- Unknown blocks and fields remain non-executable and must not be dropped.
- Block-to-native-action conversion requires independent semantic-parity tests. Until then, imported content remains inert.

## Integration workflow

1. Find a maintained project with a compatible licence.
2. Inspect its actual source, licence, release history, dependencies and security-sensitive paths.
3. Pin the exact upstream revision.
4. Isolate reused code behind a MAINO-owned interface.
5. Preserve notices and update the third-party inventory.
6. Add unit, regression, malformed-input and Android compatibility tests.
7. Document what was reused, adapted, independently implemented or rejected.
8. Keep changes in a reviewable branch/PR until checks pass.

Do not import an entire project when a small component is sufficient. Do not remove existing features or tests to make an integration compile.

## Security and user control

Third-party code must not bypass MAINO's permission model, approval records, execution admission, audit history or sandbox. No imported workflow may grant itself privileges or silently enable observation.

## Required records

Maintain `THIRD_PARTY_NOTICES.md`, `docs/OPEN_SOURCE_RESEARCH.md`, this policy, and per-integration records of upstream revision, licence, modified files, supported versions, tests and limitations.

When a licence or rights question is unclear, stop that reuse path and choose an independent implementation or seek permission.

## Product commitment

MAINO EVOLVE is an independent, open-source-friendly automation platform designed to interoperate with existing ecosystems. It will maximize legitimate reuse, give proper credit, preserve user data and favour tested compatibility over proprietary code appropriation.
