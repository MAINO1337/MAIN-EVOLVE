# Open-source-first and compatibility policy

## Decision

MAINO EVOLVE uses an open-source-first integration strategy. Prefer mature, maintained, licence-compatible implementations over rebuilding equivalent functionality. When a useful system is proprietary or its licence does not permit reuse, implement an independent compatibility layer instead of copying its implementation.

This policy applies to application code, libraries, tools, generated files, schemas, datasets, icons, fonts, documentation, test fixtures and build assets.

## 1. Source admission gate

Before code or assets enter the repository, record:

- Project name and canonical upstream URL.
- Exact upstream commit or release tag; never rely on a moving default branch.
- Copyright holder(s) and the exact licence file/version.
- Whether the proposed material is source code, generated output, data, an asset, documentation or a protocol/format description.
- Files and lines copied or adapted, plus the integration destination.
- Required notices, attribution, source-offer or redistribution obligations.
- Transitive dependency licences and Android/toolchain compatibility.
- Security posture, maintenance status and relevant known limitations.

A public GitHub repository is not automatically open source. If no licence is declared, treat its code as all-rights-reserved and do not copy, adapt, vendor or redistribute it. Public documentation may be studied and facts may inform an independent implementation, subject to applicable law and careful provenance.

## 2. Licence compatibility

- MIT, BSD and Apache-2.0 code may be considered for integration after review. Preserve all required notices; for Apache-2.0 also retain applicable NOTICE material and record modifications.
- Copyleft licences (including GPL and AGPL) require a deliberate product-wide licensing and distribution review before linking, combining, modifying or redistributing covered code. Do not silently mix incompatible licensing obligations into the Android application.
- LGPL and other weak-copyleft licences require a separate linking, replacement and source-compliance review.
- Source code, binary libraries, generated output, datasets and visual assets can have different licences. A code licence does not automatically cover logos, icons, fonts, sample content, app branding or proprietary data.
- Acknowledgement is not a substitute for permission. A copyright notice does not make unlicensed copying lawful.

## 3. Compatibility instead of proprietary copying

For proprietary automation products, including LlamaLab Automate and MacroDroid:

- Do not copy or redistribute proprietary application code, APK contents, libraries, icons, fonts, strings, branding or other protected assets without explicit permission.
- Do not imply affiliation, endorsement or official compatibility certification.
- Build independent import/export adapters against documented or lawfully reverse-engineered observable formats and behaviour, subject to applicable legal restrictions.
- Attribute third-party research accurately, and distinguish format compatibility from source-code reuse.
- Keep unsupported or ambiguous imported content intact as opaque data. Never silently discard it or convert it into a different action merely because the names look similar.
- Only map a source action to a native action after its arguments, defaults, timing, branching, error behaviour, permissions and side effects have been tested for semantic parity.
- Imported flows remain inert until parsing, structural validation, capability checks and explicit user approval are complete.

Compatibility claims must be version-scoped and supported by real fixtures. Synthetic tests establish internal consistency, not compatibility with the original application.

## 4. MAINO EVOLVE canonical architecture

The MAINO EVOLVE native workflow model is the canonical internal representation. Third-party editors, interpreters and file formats are adapters around it; they must not silently become the source of truth.

Every adapter must define:

1. Supported source versions and feature subset.
2. Lossless fields and unknown-field preservation.
3. Unsupported-feature diagnostics.
4. Import validation and resource limits.
5. Export behaviour and round-trip guarantees.
6. Semantic mapping tests for every executable action.
7. Explicit approval and capability requirements.

Preserve original payloads and source metadata when safe and practical. If an edit cannot be represented without data loss, warn the user and retain the original source rather than silently producing a destructive export.

## 5. Open-source integration workflow

For each proposed integration:

1. Search for an actively maintained project with a compatible licence.
2. Inspect the actual source, licence, release history, dependency graph and security-sensitive paths.
3. Pin the exact upstream revision.
4. Isolate the integration behind a MAINO-owned interface.
5. Retain required notices and add an entry to the third-party inventory.
6. Add unit, regression, malformed-input and Android compatibility tests.
7. Record what was reused, adapted, independently implemented or rejected.
8. Keep the integration in a reviewable branch/PR until required checks pass.

Do not import an entire project when a small, well-understood component is sufficient. Do not remove existing functionality or tests merely to make an integration compile.

## 6. Automate .flo compatibility

The .flo workstream follows a strict separation:

- Reusable MIT-licensed implementation code from AutomateWebBuilder may be adapted with its required notices.
- LlamaLab Automate application code, APK contents, proprietary assets and branding are excluded unless separately authorized.
- A schema generated from an Automate installation must have recorded version and provenance, and must not include copied proprietary assets or application content.
- A decoder must enforce bounded input, object, collection, recursion and output sizes.
- A decoded file is not considered compatible until real files from the claimed Automate versions pass byte-exact untouched round trips.
- Edited exports require separate preservation tests; unsupported blocks and fields must not be dropped.
- Block-to-native-action conversion requires independent semantic-parity tests. Until then, decoded content remains non-executable.

## 7. Security and user control

Third-party code must not bypass MAINO EVOLVE's permission model, approval records, execution admission, audit history or sandbox. No imported workflow may grant itself privileges, silently enable observation, or invoke privileged operations without the relevant user-authorized capability.

## 8. Required repository records

Maintain:

- `THIRD_PARTY_NOTICES.md` for required notices and licence texts.
- `docs/OPEN_SOURCE_RESEARCH.md` for research decisions and compatibility findings.
- This policy for admission and integration rules.
- Per-integration documentation recording upstream revision, licence, modified files, supported versions, tests and limitations.

When a licence is unclear or a rights question cannot be resolved from authoritative information, stop that reuse path and choose an independent implementation or seek permission.

## 9. Product commitment

MAINO EVOLVE aims to be an independent, open-source-friendly automation platform that interoperates with existing ecosystems. It will give proper credit, preserve user data, respect upstream licences and ownership, and favour tested compatibility over proprietary code appropriation.
