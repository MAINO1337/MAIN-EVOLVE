# Automation Studio — technical notes

## Flow model
A flow is a typed directed graph. Each block has a stable ID, type, title, and string configuration map. Edges connect block output ports to other blocks. Supported ports are NEXT, YES, NO, and ERROR. A flow can also carry variables, constraints, and source-format metadata.

## Current editor
The current editor supports a block palette, block parameter editing, sequential connections, selecting saved flows, validation, local persistence, and native JSON import/export. It is a first implementation, not yet a drag-and-drop canvas. Branch and loop nodes are represented in the model; the UI still needs dedicated connector editing.

## MacroDroid-style model
Triggers, actions, and constraints map into the same graph. EVOLVE's JSON interchange can import/export this model. It is not a claim of direct compatibility with MacroDroid's encrypted full backup archive.

## LlamaLab Automate .flo
The file header reader checks the LAFl signature, version, next statement ID, and declared top-level object count. The original binary payload is preserved when imported. Block-level decoding is intentionally not attempted without verified field layouts. Automate's format is an object graph with back-references, action/decision connector semantics, and per-block serialization layouts; the official docs describe the flow/fiber model, while reverse-engineered references show why each block requires independent support and validation.

Next implementation milestones:
1. Port the binary object graph reader/writer.
2. Add a registry of verified block IDs and field schemas, initially FlowBeginning, Delay, VariableAssign, ActivityStart, and basic decisions.
3. Preserve unknown block payloads byte-for-byte and prevent execution of unknown blocks.
4. Add fixture-based byte-exact tests.
5. Validate generated files by importing them into the actual Automate app on a device/emulator with Automate installed.

## Shizuku/Rish
Shizuku permission is requested only after the user taps the access button. The current terminal exposes an exact allow-list of read-only diagnostic commands. The current process bridge uses Shizuku's API; Rish binary import/installation and interactive TTY support are still outstanding. Never claim root: Shizuku may run as shell UID 2000 under ADB or root UID 0 under a root-backed service, and the effective capabilities differ.
