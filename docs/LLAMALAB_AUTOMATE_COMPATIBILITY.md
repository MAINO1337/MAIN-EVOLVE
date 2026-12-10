# LlamaLab Automate compatibility research

## Current integration status

The import preview now displays the detected version, declared object count, file size, readable-text-fragment count, and a shortened SHA-256 fingerprint in Automation Studio.

MAINO EVOLVE currently recognizes the binary `.flo` envelope and preserves the original bytes. The import path is intentionally non-destructive. The current phase adds file inspection metadata (format version, declared top-level object count, byte size, SHA-256 fingerprint, and a count of printable text fragments).

**It does not yet decode the Automate statement graph into editable MAINO nodes, nor does it write native `.flo` files.** A file being recognized is not the same as being fully compatible.

## Findings from the supplied sample

The user-supplied `Captive_Portal_Auto_Login_FIXED.flo` was inspected locally and is not copied into this public repository.

- Size: 1,053 bytes
- Magic: `LAFl`
- Version: 115
- Declared top-level object count: 24
- SHA-256: `46b96d90c8d51ff12cf29758cca2f5175ca7a8729be86097737ef3a830d323c9`

The binary contains human-readable strings related to a captive-portal sign-in flow, including a title, UI text-match expressions, and Android captive-portal package identifiers. These are string observations only; they do not establish a complete block-by-block interpretation.

## Automate execution model

LlamaLab documents a flow as a graph of blocks connected by lanes. A running flow creates one or more fibers. Action blocks have an OK outcome; decision blocks have YES and NO outcomes. Fibers can run concurrently and maintain independent variable values. Blocks also distinguish compile-time options, run-time input expressions, and output variables.

This matters for compatibility: flattening a flow into a simple ordered list would lose branches, shared references, parallel execution, and variable semantics.

## Binary format research

A public reverse-engineering project, `stevendejongnl/automate-flo`, describes an observed `.flo` envelope with:

- Big-endian 32-bit `LAFl` magic
- Big-endian 16-bit format version
- Zig-zag LEB128 next-statement identifier
- Unsigned LEB128 top-level object count
- Serialized objects with typed identifiers and back-references

Its published notes are based on Automate 1.53.2 and report observed version 114. The supplied sample is version 115, so compatibility must be verified against this newer version rather than assuming the old observations are complete. The repository did not expose a license file when checked; MAINO EVOLVE does not copy its implementation code. Its format notes are treated as reverse-engineering research, not an official LlamaLab specification.

## Design rules for the decoder

1. Preserve the exact original byte array and its fingerprint.
2. Enforce file-size, object-count, nesting, string-length, and varint limits.
3. Parse only block types with a verified field layout for the detected format version.
4. Preserve unknown blocks and references without inventing connector semantics.
5. Do not convert an unknown block into an executable shell/action node.
6. Maintain separate IN, OK, YES, NO, failure, and other block-specific connectors where applicable.
7. Keep unsupported blocks visible as opaque nodes, with their original payload retained.
8. Verify every writer implementation by importing its output into the real Automate app. A self-round-trip test alone is insufficient.

## Android runtime and permissions

Automate documents privileged shell execution as using the identity that started its privileged service (root or ADB shell), not as an unrestricted app-level privilege. Its documentation also warns that the privileged service is not officially supported and may not work on all devices. Wi-Fi state changes have Android-version and OEM limitations; Automate specifically documents legacy-extension/workaround caveats on Android 10+ and Huawei/Xiaomi-class devices.

MAINO EVOLVE must therefore show the actual execution identity and permission state, require explicit user authorization, and provide a safe fallback when an operation is unavailable. Shizuku authorization cannot be silently granted by the app.

## Research sources

- LlamaLab, [Flow and fiber model](https://llamalab.com/automate/doc/flow.html)
- LlamaLab, [Flow beginning block](https://llamalab.com/automate/doc/block/flow_beginning.html)
- LlamaLab, [Privileged shell command](https://llamalab.com/automate/doc/block/shell_command_privileged.html)
- LlamaLab, [Wi-Fi set state block](https://llamalab.com/automate/doc/block/wifi_set_state.html)
- LlamaLab, [ADB / privileged service documentation](https://llamalab.com/automate/doc/adb.html)
- LlamaLab, [FAQ and flow reliability guidance](https://llamalab.com/automate/doc/faq.html)
- Community reverse-engineering research: [stevendejongnl/automate-flo](https://github.com/stevendejongnl/automate-flo)

Official LlamaLab documentation is authoritative for Automate's documented behavior. The binary serialization observations are reverse-engineered and version-sensitive.

## Binary reader foundation

MAINO EVOLVE now has a separate bounds-checked primitive reader for the observed Automate binary envelope:

- unsigned LEB128 values with 64-bit overflow checks;
- signed zig-zag LEB128 values;
- length-prefixed modified UTF-8 strings;
- object null/new-object/back-reference tokens;
- bounded byte reads and explicit trailing-data checks.

This is intentionally not described as a complete graph decoder. The reader does not skip unknown block payloads or invent field layouts. Object references are validated separately from object construction so block schemas can be added incrementally and safely.


## Version capability registry

The inspector now classifies the outer envelope separately from graph-decoding capability:

| Format version | Envelope evidence | Block graph decoding |
|---|---|---|
| 114 | Observed in the cited reverse-engineering research | Disabled; no verified block serializers registered |
| 115 | Confirmed against the supplied sample file | Disabled; no verified block serializers registered |
| Other versions | Unknown to the current registry | Disabled |

The import card displays this capability status. Unknown versions are not silently treated as compatible. This registry is an explicit compatibility gate, not a claim that either version's block payloads are decoded. New block schemas must be added only after their field layouts and connector semantics are verified for the relevant version.
