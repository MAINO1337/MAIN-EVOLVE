# Automation Studio — technical notes

## Flow model
A flow is a typed directed graph. Each block has a stable ID, type, title, and string configuration map. Edges connect block output ports to other blocks. Supported ports are NEXT, YES, NO, and ERROR. A flow can also carry variables, constraints, and source-format metadata.

## Current editor
The current editor supports a block palette, block parameter editing, output-port connections, selecting saved flows, local persistence, structural and semantic validation, native JSON import/export, editable flow variables, bounded condition expressions, configurable virtual-device simulation, and simulation traces. It remains a vertically arranged editor rather than a freeform drag-and-drop canvas; complex graph authoring and visual layout remain future work.

## MacroDroid-style model
Triggers, actions, and constraints map into the same graph. EVOLVE's JSON interchange can import/export this model. It is not a claim of direct compatibility with MacroDroid's encrypted full backup archive.

## LlamaLab Automate .flo
The current bounded reader verifies the LAFl envelope and supports format version 114. It handles object references/back-references and a small independently implemented registry of 13 serializer/object IDs. The native translator maps five supported block types (Flow beginning, Delay, Wi-Fi network connected decision, Assign variable, and Battery level) into MAINO's graph. Other decoded-but-unmapped blocks remain opaque; unsupported object types and versions retain the original binary rather than guessing field layouts. The original .flo bytes are preserved for exact source export. This is not a general .flo writer: editing the translated native graph does not rewrite the original Automate graph.

Remaining compatibility milestones:
1. Expand the verified block registry only when field layouts and connector semantics are independently validated.
2. Preserve unknown block payloads and graph references byte-for-byte; never silently drop unsupported nodes.
3. Add representative real-world fixtures and byte-exact preservation tests.
4. Validate imports against the actual Automate app on a device/emulator. Synthetic parser tests alone do not establish broad compatibility.

## Shizuku/Rish
Shizuku permission is requested only after the user taps the access button. The diagnostic terminal exposes an exact allow-list of read-only commands. A separate Rish path can install a shell script and DEX into app-private storage, then run user-entered commands after per-command confirmation; this path is not restricted to the diagnostic allow-list and can have side effects. File validation checks basic structure, not cryptographic authenticity. Interactive TTY support, UserService migration, trusted-distribution verification and device-specific compatibility testing remain outstanding. Never claim root: Shizuku may run as shell UID 2000 under ADB or root UID 0 under a root-backed service, and the effective capabilities differ.
