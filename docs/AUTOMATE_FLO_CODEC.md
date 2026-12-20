# Automate .flo compatibility implementation

## Current implementation boundary

MAINO EVOLVE now has:

- Bounded big-endian scalar and byte readers/writers.
- Unsigned 64-bit LEB128 and zig-zag signed 32/64-bit values.
- Java modified UTF-8, including encoded NUL and UTF-16 surrogate pairs.
- A header reader using the shared binary primitives.
- A schema-driven object-graph decoder with nulls, object back-references,
  version-gated fields, arrays, varargs, key/value pairs, primitive values,
  built-ins, plug-in payloads, and strict resource limits.
- A schema-driven graph encoder that preserves object identity and decoded
  back-references, with synthetic byte-exact round-trip tests.
- Strict schema-loader checks for duplicate fields, unsupported primitive and
  builtin handlers, invalid operation placement, invalid legacy-varargs
  metadata, unknown wire operations, unresolved/manual layouts, and malformed
  version ranges.
- Optional importer integration that accepts a schema decode only when
  re-encoding reproduces the exact original byte stream. Failed or incomplete
  decoding falls back to the original opaque payload.
- A provenance-aware schema packager at
  `tools/automate_flo/package_schema.py`, with Python regression tests. It
  validates an extracted schema, requires an APK SHA-256 and app/format
  version, rejects unresolved entries, and emits deterministic schema and
  provenance JSON.

The JSON interchange importer is a separate path; it is not a binary decoder.
A schema asset is optional and must not be treated as proof of compatibility
merely because it parses.

## Upstream compatibility research

The binary reader/writer and schema-generation approach are informed by
[AutomateWebBuilder](https://github.com/SMUsamaShah/AutomateWebBuilder), an
MIT-licensed independent implementation. The reviewed upstream revision for
the version-aware schema-read-window hardening is
`7f47ef8f0b6ea6a64275dd82d743b1017de25f86` (Automate 1.54 support and
overlapping generated-read rejection). Relevant upstream sources include
`src/flo/binary.ts`, `src/flo/codec.ts`, `src/flo/model.ts`, and
`tools/generate_schema.py`.

MAINO EVOLVE adapts the reusable wire primitives and schema validation
approach; it does not copy the upstream generated Automate schema, block
catalog, app strings, icon metadata, APK, or LlamaLab-owned assets. The
generator itself requires an APK that the operator is authorized to inspect.
Every packaged schema must carry the APK hash and app/format provenance.

The packager also retains the upstream `cast` metadata (for example,
`statement`, `expression`, and `variable`) because statement-reference
casts determine which object fields become editable graph connectors. A
`statement` cast is accepted only on an object-reference wire operation.

A schema field may appear in more than one disjoint format-version window.
The Android schema loader and Python packager now permit those non-overlapping
windows but reject any inclusive overlap for the same field in the same type.
This prevents a decompiler's duplicated read tail from consuming the same
serialized bytes twice while retaining legitimate version-specific layouts.

## Building a versioned schema from an authorized APK

The packager deliberately does not decompile an APK or guess serializer
layouts. First use the MIT-licensed AutomateWebBuilder extraction/generation
approach against an Automate APK you are authorized to inspect. Review the
extracted field order and version gates against the decompiled serializer
methods; resolve every manual entry. Do not commit the APK, decompiled app
assets, or LlamaLab-owned branding.

Prepare two local JSON inputs:

- `generated-schema.json`: the type registry emitted by the extraction
  workflow, keyed by numeric type ID.
- `provenance.json`: the exact Automate app version, .flo format version,
  SHA-256 of the inspected APK, and the extraction/generator source.

Example provenance structure:

```json
{
  "automate_version": "version-from-the-installed-apk",
  "format_version": 35,
  "apk_sha256": "64-character-lowercase-sha256",
  "generator_source": "AutomateWebBuilder generation tools plus reviewed extraction"
}
```

Run:

```bash
python3 tools/automate_flo/package_schema.py \
  --schema generated-schema.json \
  --provenance provenance.json \
  --out-schema app/src/main/assets/automate_flo_schema.json \
  --out-provenance app/src/main/assets/automate_flo_schema.provenance.json
```

Run the packager regression tests:

```bash
python3 -m unittest discover -s tools/automate_flo -p 'test_*.py' -v
```

Review both outputs before committing them. The schema digest in the
provenance sidecar must match the packaged schema. The app loads the schema
only when both assets are present and the runtime verifies the schema SHA-256,
APK SHA-256 syntax, source/app metadata, format-version range, and entry count.
The digest binds the sidecar to the schema JSON; it does not cryptographically
authenticate the APK, generator, or publisher. In-app trust comes from the
signed MAINO EVOLVE release containing those assets. If the sidecar is absent
or does not match, schema loading fails closed and the importer preserves the
original .flo bytes without attempting a decode.
Retain the sidecar with every schema release. A packaged schema is not
automatically trusted: it must still pass the app's Kotlin loader and
real-file round-trip tests.

## Schema provenance and release upgrades

For each schema update:

1. Record the Automate app version and accepted .flo format version.
2. Generate the type registry and ordered field operations from the app's
   serialization methods, including inclusive min/max format-version gates.
3. Reject unresolved or manual entries rather than guessing their layouts.
4. Run byte-exact decode/encode round-trip tests against real .flo fixtures
   from multiple format versions.
5. Verify edited-file preservation separately from untouched round trips.
6. Keep unknown types and unsupported payloads non-executable.

A successful parse alone is not proof that the schema is complete. The encoder
currently has synthetic-fixture round-trip coverage only. Next, supply a
verified schema generated from an authorized APK and run byte-identical
round-trip tests against real Automate files across multiple format versions.
After a schema passes provenance validation and byte-exact round-trip checks,
`AutomateFloEditableGraph` resolves object identity and projects statement ports.
`AutomateFloGraphFlowAdapter` can expose up to 250 statements as opaque review
nodes in the MAINO canvas, with original binary bytes retained in the flow
record. These nodes remain validator-blocked and cannot be executed. The graph
projection is not a semantic translation of LlamaLab actions; action-by-action
mapping still requires verified behaviour and explicit approval.

## JSON interchange block mapping boundary

The separate JSON interchange adapter currently maps only the manual flow
entry (`flowBegin`) and a validated delay (`delay`) into native graph
blocks. Recognized but not semantically equivalent actions such as
`toastShow` and `appStart`, as well as Wi-Fi state mutation, remain opaque
with blocking diagnostics. Their original configuration and the complete
source JSON are retained. A similar-looking Android action is not sufficient
evidence of behavioural parity: each mapping must account for arguments,
flags, platform restrictions, timing and error/continuation ports before it
can become executable.

## Safety boundary

Decoding is passive. It does not execute Automate blocks, grant Android
permissions, change device settings, or convert unknown actions into executable
MAINO actions. Any later execution mapping requires explicit per-block semantic
validation and user approval.

## Third-party licensing and ownership

The binary wire implementation is adapted from AutomateWebBuilder, whose code
is distributed under the MIT licence. See [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)
for attribution and the included licence notice.

Automate, the .flo format, the Automate application, and AutomateIcons are
LlamaLab property. MAINO EVOLVE is independent and is not affiliated with or
endorsed by LlamaLab. The MIT licence for AutomateWebBuilder code does not
grant rights to LlamaLab-owned application assets or branding.
