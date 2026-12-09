# MAINO EVOLVE

A local-first Android automation research laboratory that observes permitted device events, discovers patterns, simulates candidate workflows, and evolves automation proposals for explicit user approval.

## Project status

**Phase 1 — Foundation in progress.** This repository is being bootstrapped as a native Kotlin Android application. Core capabilities will be introduced in independently testable stages.

## Safety model

- Offline-first; no cloud dependency for core operation.
- Observation is permission-gated and data-minimised.
- Candidate workflows run in a deterministic sandbox before deployment.
- Generated workflows cannot grant themselves permissions.
- Real-world automation requires explicit approval.
- The initial release does not execute generated device actions.

## Build

Open this repository in Android Studio with Android SDK 35 installed. The project uses Gradle Kotlin DSL and GitHub Actions for CI.
