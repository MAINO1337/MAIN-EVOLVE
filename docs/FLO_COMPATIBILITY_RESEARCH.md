# Automate .flo compatibility research note

Research date: 2026-12-18
Target: MAINO EVOLVE W5 — .flo import/export and expression engine

## Candidate research source

Repository: https://github.com/stevendejongnl/automate-flo
Inspected default-branch commit: `bca2a0d1502ec97cac22d8f13250d859a3c39fee`

The repository describes itself as a reverse-engineered reader/writer for LlamaLab Automate `.flo` files. Its README reports support for 90 of 423 Automate block types and says each supported block has a fixture. It documents a methodology based on decompiling Automate 1.53.2, tracing serializer classes, comparing real exported files and validating imports against the actual Automate app. Treat these as upstream project claims until independently reproduced.

## License and reuse decision

The GitHub repository metadata reports no license, and the inspected default-branch tree contains no root LICENSE file. Therefore:
- Do not copy its Python parser, block definitions, fixture files, tests, or other code into MAINO EVOLVE.
- Do not bundle its contributed .flo samples as MAINO test fixtures without permission from the relevant authors.
- Use the public README and reverse-engineering notes as research leads only.
- Reimplement independently from verified format observations and user-provided fixtures; record provenance for each observed field layout.

This is a deliberate license boundary, not a technical rejection of the research.

## Engineering implications for MAINO

1. The existing Kotlin decoder is explicitly partial and currently verifies version 114 layouts. Do not label it full-compatible.
2. Adopt a block-coverage ledger keyed by Automate version and block type ID. Each entry must identify the exact verified field sequence, expression types, connection semantics, fixture provenance and decoder test.
3. Keep unknown block payloads opaque and preserve the original source bytes. Unknown blocks must never become executable through a guessed mapping.
4. Separate structural recognition from semantic support: a recognized file can still contain unsupported blocks.
5. Build a real fixture corpus from user-supplied exports and fixtures whose licensing/permission is clear. Include small isolated blocks and complex multi-block flows with arrays, dictionaries, extras, branches, loops and expression wrappers.
6. Add byte-exact round-trip tests for unchanged imported payloads and semantic round-trip tests for decoded/re-encoded supported subsets.
7. For each supported block, verify import acceptance in the actual Automate app where feasible. A parser passing its own unit tests is not proof that Automate accepts the generated file.

## Immediate next implementation work

- Add a decoder capability report that lists supported, preserved-opaque and rejected block IDs per imported flow.
- Keep import success separate from execution readiness.
- Add test fixtures only after provenance and permission are recorded.
- Expand decoder coverage in small groups, with tests committed alongside each group.
- Do not reverse-engineer proprietary app code into this repository; use independently written format logic and public behavioural evidence.

## Sources

- Research repository: https://github.com/stevendejongnl/automate-flo
- Reverse-engineering notes: https://github-wiki-see.page/m/stevendejongnl/automate-flo/wiki/Reverse-Engineering-Notes
- Official Automate examples and expression documentation: https://llamalab.com/automate/doc/examples.html
- Official Automate app overview: https://llamalab.com/automate/
