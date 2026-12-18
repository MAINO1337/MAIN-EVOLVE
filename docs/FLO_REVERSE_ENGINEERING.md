# LlamaLab Automate .flo interoperability research

## Objective

Implement an independent, native Kotlin compatibility layer for importing Automate .flo flows into MAINO EVOLVE. This document records verified wire-format observations, the current implementation boundary, and the validation method. It is not a claim of complete Automate compatibility.

## Research sources

- LlamaLab official Flow model: https://llamalab.com/automate/doc/flow.html
- LlamaLab official expressions: https://llamalab.com/automate/doc/expression.html
- LlamaLab official values: https://llamalab.com/automate/doc/value.html
- LlamaLab official function catalogue: https://llamalab.com/automate/doc/function/index.html
- LlamaLab official block catalogue: https://llamalab.com/automate/doc/block/index.html
- Public reverse-engineering research: https://github.com/stevendejongnl/automate-flo

The public research repository documents its reader/writer, per-block field notes, fixtures and real-app import test method. Its README reports 90 implemented layouts out of 423 identified block types for Automate 1.53.2. MAINO EVOLVE uses this as a research reference and independently implements its Kotlin parser/runtime; proprietary Automate code is not copied.

## Wire format (verified target: version 114)

- Big-endian 32-bit magic 0x4c41466c (ASCII LAFl).
- Big-endian 16-bit format version.
- Signed zigzag LEB128 next-statement ID.
- Unsigned LEB128 top-level object count.
- Each object begins with a signed zigzag LEB128 type ID:
  - zero: null;
  - negative: back-reference to an earlier object in the object table;
  - positive: first occurrence, followed by type-specific fields.
- Fixed-width doubles are big-endian IEEE-754 values.
- Strings use a length-prefixed modified-UTF representation.
- Statement identity and editor grid coordinates precede action/decision-specific fields.

Object back-references are important: they preserve shared objects and graph cycles. The reader must maintain one object table for the entire stream, not parse each branch independently.

## Block inheritance and graph semantics

- Base statement: statement ID, cell X, cell Y.
- Action: one continuation reference (OK / NEXT).
- Decision: positive and negative branch references (YES / NO).
- Intermittent action/decision variants add a continuity field.
- Level decisions add min/max level and optional output variable fields.
- FlowBeginning adds title/hidden/parallel and optional variable/fiber metadata.

The Automate model is not equivalent to a simple list. Fibers can run concurrently and each has its own variables. MAINO EVOLVE's current runtime is a bounded single-path executor; fiber cloning, cross-fiber variable handoff, waits/continuity and full stop/error semantics remain compatibility work.

## Implemented in MAINO EVOLVE

- Strict version-114 header and object-table parsing, bounds checks and object back-reference resolution.
- Exact original source payload retained on decoded imports, allowing lossless preservation/export even when some nodes are unsupported.
- Verified statement layouts currently include FlowBeginning, ActivityStart (including category/extras/flags/launch-options/chooser expression fields), AppKill, Delay, selected app/device/radio/battery decisions and actions, VariableAssign, ToastShow, LogAppend, Label, ExpressionDecision, CarModeEnabled, ArrayAdd, ArrayRemove, ArraySet, DictionaryPut and DictionaryRemove.
- Array and dictionary mutation actions operate on workflow variables using typed expression values.
- Bounded expression parser currently supports numeric/text/null values, array/dictionary literals, indexing, arithmetic, comparison, logical and bitwise operators, ternary expressions, basic string interpolation, common math/string/container functions, hex/binary literals and BigInteger literals.
- Unsupported expression syntax or unknown statement layouts fail explicitly; the importer retains the original bytes rather than silently inventing field offsets.

## Known gaps — do not claim these are supported yet

1. ActivityStart categories, extras, flags, activity options and chooser options are retained as source text when represented by the supported scalar/string expression wrappers. A synthetic regression fixture now covers populated values for all five fields. Exact parity with real exported flows, typed nested object encodings and less common expression forms remains unverified; the original source payload is still retained.
2. The expression engine is a useful subset, not a full implementation of every Automate function, formatting rule, conversion type, regular-expression flag or runtime global.
3. BigInteger arithmetic is partially supported; exact compatibility for every operator and mixed numeric case is not yet verified.
4. Many of the 423 registered Automate block types still lack a verified Kotlin field layout and native provider.
5. Fibers, Fork, Variables give/take, Goto/Label semantics, subroutines, continuity/wait modes, error propagation and concurrent scheduling are not yet equivalent to Automate.
6. Android capabilities remain subject to Android API level, permissions, Shizuku availability and OEM background restrictions.

## Required verification protocol

For each new block layout:

1. Obtain a flow exported by a real Automate installation with that block configured.
2. Record Automate version, block type ID, editor fields and whether optional values are empty or populated.
3. Decode with a fixture-backed test that checks exact field values and graph references.
4. Import the same fixture into the real Automate application as a compatibility cross-check when testing a writer or modified binary.
5. Run MAINO EVOLVE unit tests, Android lint, instrumentation on an emulator/device, and runtime behavior tests.
6. Mark a block as executable only after both decoding and native runtime behavior have tests. Otherwise retain it as an opaque source node and prevent execution.

## Next implementation priorities

- Add typed collection values and ActivityStart extras/categories/options, based on actual exported fixtures.
- Expand the block registry in small batches, prioritizing common triggers, variable/array/dictionary blocks, flow control, file/network and Android intents.
- Replace the current single-path executor with a persisted fiber scheduler and isolated variable scopes.
- Add explicit trigger/continuity semantics and event-to-fiber routing.
- Build a fixture corpus with format-version metadata and regression coverage.
