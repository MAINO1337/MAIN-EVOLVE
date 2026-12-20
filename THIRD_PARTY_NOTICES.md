# Third-party software notices

## NexFlow — Apache License 2.0

Vendored and adapted source under `app/src/main/java/com/nexflow/**` originates
from the NexFlow Android automation project:

- Project: https://github.com/ADSFAaron/NexFlow
- Copyright: 2026 ADSFAaron and the NexFlow contributors
- License: Apache-2.0
- Upstream license: `licenses/NexFlow/LICENSE-2.0.txt`
- Upstream attribution notice: `licenses/NexFlow/NOTICE`

MAINO EVOLVE is an independent project. The imported NexFlow components have
been adapted behind MAINO-owned interfaces and are not a NexFlow distribution.
The upstream NOTICE is retained. Individual source files retain their NexFlow
copyright and Apache-2.0 headers. Changes made within the vendored package are
tracked in this repository's commit history.

## KotlinFlow — MIT

The app uses `io.github.joaonart:kotlinflow:1.0.1` for its Jetpack Compose
node-canvas model. `KotlinFlowGraphAdapter` keeps MAINO's persisted
`AutomationFlow` as the source of truth.

- Project: https://github.com/joaonart/KotlinFlow
- Copyright: 2026 João Alves
- License: MIT
- License text: `licenses/KotlinFlow/LICENSE-MIT.txt`

## Shizuku-API — MIT

The app uses `dev.rikka.shizuku:api:13.1.5` and
`dev.rikka.shizuku:provider:13.1.5` for the user-authorized Shizuku bridge.

- Project: https://github.com/RikkaApps/Shizuku-API
- Copyright: 2021 RikkaW
- License: MIT
- License text: `licenses/Shizuku-API/LICENSE-MIT.txt`

The Shizuku manager application itself is not bundled by this source notice.

## AutoMatrix — MIT (research reference only)

AutoMatrix was reviewed for cooldown, loop-prevention and state-restoration
patterns. EVOLVE's `WorkflowExecutionGuard` is an independent implementation;
AutoMatrix source code is not vendored.

- Project: https://github.com/Shishir-ip/AutoMatrix
- Copyright: 2026 SHISHIR
- License: MIT

## Other Android dependencies

AndroidX/Jetpack Compose, Kotlinx Coroutines and Kotlinx Serialization are
Apache-2.0 projects. The app's direct and transitive dependencies retain their
own licenses and copyright notices; see the Gradle dependency declarations.


## Cue — MIT

EVOLVE adapts Cue's sensor-trigger and pickup-detection approach, reimplemented
for EVOLVE's bounded event lifecycle. No Cue runtime is vendored.

- Project: https://github.com/Rujul-Rumale/Cue
- Upstream revision: `376e4b37274368cd4a3af8194764df0ee19fefa0`
- License text: `third_party/Cue-LICENSE`
- Attribution: `third_party/NOTICE`
