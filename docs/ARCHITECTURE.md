# MAINO EVOLVE Architecture

## v0.1 scope
The first release establishes a native Android shell, a local Room event store, app-active network observation, deterministic pattern and experiment primitives, and a basic genetic genome engine.

## Safety boundaries
- The v0.1 observer runs only while the app process is active.
- The sandbox evaluates workflow structure and simulated cost; it does not execute Android actions.
- No generated workflow can request or grant permissions.
- Real-world automation execution is intentionally absent from v0.1.
- Device observations are stored locally.

## Evolution pipeline
Observe -> normalise -> persist -> discover patterns -> create opportunity -> generate candidate -> validate -> replay/simulate -> score -> evolve -> request approval.

## Planned modules
Observation, learning, experimentation, genome evolution, automation compiler/runtime, memory, permission firewall, and diagnostics are separated by interfaces and can be split into Gradle modules as the product grows.
