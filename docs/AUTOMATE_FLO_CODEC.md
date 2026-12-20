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

The JSON interchange importer is a separate path; it is not a binary decoder.
A schema asset is optional and must not be treated as proof of compatibility
merely because it parses.

## Schema provenance and release upgrades

Do not invent or hand-maintain a partial schema. Generate it from an authorized
copy of the relevant Automate APK, using a reproducible extraction process
based on the MIT-licensed AutomateWebBuilder generation approach. The APK itself
must not be committed or redistributed.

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
Only after that should decoded statements be projected into the MAINO flow editor.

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
