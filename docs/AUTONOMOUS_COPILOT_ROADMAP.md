# MAINO EVOLVE — Autonomous Copilot Product Requirements

## Product behaviour
MAINO EVOLVE is an autonomous Copilot. With user-enabled observation, it continuously evaluates permitted local signals, identifies useful opportunities, explains why they matter, proposes an action, checks capability and permission state, executes only within the configured policy, verifies the outcome, and records a concise status. The user can disable any capability independently and can launch quick actions manually.

## Phone optimizer
- Observe battery, charging, storage pressure, network state, and supported device-health signals.
- Provide per-optimization enable/disable and automatic/manual preferences.
- Prioritize reversible, low-risk actions and verify results.
- For protected Android/OEM settings, open the relevant system settings page and request user action. Do not claim silent control where Android does not expose it.
- Do not use fake RAM cleaners, kill arbitrary processes, disable security services, or change accessibility/security controls without explicit authorization.

## Storage intelligence
- Scan user-authorized local photos, videos, audio and documents through scoped Android media/document access.
- Calculate content hashes for exact duplicate detection; similar names or file sizes alone are not proof of duplication.
- Present a reviewable reclaim estimate, preserve a chosen original, and move/delete only after explicit approval.
- Trash/bin emptying is a separate destructive action with a clear confirmation and undo/retention warning.
- Google Drive and Google Photos are separate account integrations. They require OAuth, user-granted scopes, API quota handling, and independent confirmation for deletion. Device scans must never imply cloud content was scanned.

## Terminal and maintenance recipes
- Maintain a versioned, device-aware catalogue of diagnostic and maintenance recipes.
- Each recipe declares required privilege, supported Android/API range, risk, expected output, verification and rollback.
- A one-tap "Run safe checks" action may execute read-only checks in sequence. Mutating commands require per-recipe capability checks, a preview, explicit approval, and post-action verification. Never blindly inject an opaque script bundle.
- Shizuku shell is not root. Commands must be compatible with the actual granted privilege and HONOR firmware.

## Home screen and visual system
- Ethereal glassmorphism: deep indigo/purple gradient, translucent frosted cards, soft blur and shadow, restrained lavender/mint/pale-gold accents, a breathing Copilot orb and subtle aurora movement.
- The first screen shows only Copilot state, device health, priority recommendations, and quick commands. Detailed telemetry and history live in secondary screens.
- Status vocabulary: Working, Ready, Needs permission, Awaiting approval, Pending, Complete, Attention required, Failed.
- Use concise labels, progress, and a single next action. Avoid dense terminal output on the home screen.

## Current implementation in this branch
- A central authorization policy for permission, approval, and disabled-capability checks.
- A pure phone-optimizer recommendation engine with per-category toggles and an Android device-health adapter.
- An opt-in adaptive screen-timeout action: 60 seconds normally, 30 seconds at or below 20% battery while unplugged. It requires the user to grant Android Modify System Settings access, verifies the write, and can be disabled independently.
- Optional package-level foreground-app observation gated by Android Usage Access; it records app package transitions only, never screen contents or typed data.
- A scoped MediaStore scanner and user-selected Storage Access Framework folder scanner with progress reporting, cancellation, bounded streaming SHA-256 hashing, exact duplicate groups, reviewable cleanup plans, and Android system approval for MediaStore deletion.
- A one-tap read-only Shizuku diagnostic suite.
- A premium glassmorphism Copilot home screen with compact navigation to advanced learning, terminal, workflow and activity views.
- Exact SHA-256 duplicate grouping and conservative reclaim estimates.
- Unit tests for policy, preference toggles, and duplicate logic.
- MapLibre Native in-app dark vector map with user-started offline area downloads, saved-area management, OpenFreeMap request limits, and Google Maps/Waze navigation hand-offs.
- Provider-neutral traffic freshness/confidence fusion and route-advice policy. Live traffic provider adapters and API credentials are not yet connected.
- Room-backed autonomous action ledger and handbook for saved automations plus recorded actions; flows open directly in the editor and can be deleted with confirmation.
- Per-node visual action preview cards in the handbook and editor. These are metadata-derived previews, not runtime screenshots of external apps.

## Smart Maps
- Render the map in-app with MapLibre Native and the EVOLVE dark glass control surface.
- Support explicit offline region downloads and region lifecycle management within the tile provider's published limits.
- Build traffic provider adapters only for licensed/public APIs with documented access; Google Maps and Waze are navigation hand-off targets, not unrestricted in-app traffic feeds.
- Add geocoding, route computation, location permission handling, native turn-by-turn guidance, traffic overlays, source freshness, and AI route explanations. Offline route calculation must be separately supported by an offline routing graph; offline map tiles alone do not provide directions.
- Connect route context to Copilot: destination, route state, offline coverage, traffic confidence, and saved places can become permission-scoped context for approved automations.

## Autonomous Handbook and editor
- Keep a persistent ledger for every autonomous action, including start, approval, result, failure, cancellation, and verification.
- Show all saved automation graphs and action history in one concise handbook; editing opens the exact saved graph and deletion is confirmed.
- Show a visual preview for every node in both handbook and editor. Actual third-party runtime screenshots require a separately authorized capture mechanism and must never be captured silently.
- Complete node-specific simple editors, reorder controls, branch/loop editing, screenshot capture with user permission, version history, rollback, and action-level test/preview tools.

## Required next implementation stages
1. Android health-data adapters and per-setting preference persistence.
2. MediaStore/Storage Access Framework scanning, bounded hashing, safe deletion/trash workflow and tests.
3. Google Drive/Photos OAuth and supported API adapters.
4. Recipe catalogue, dry-run/verification, permission-aware execution.
5. Copilot home screen, premium glassmorphism design system, quick actions, and concise status indicators.
6. Instrumentation and HONOR GFY-LX2 / Android 14 real-device validation.


## Device privacy and permissions
- Device-state observation and app-awareness are separate permission layers. App awareness remains inactive until the user grants Android Usage Access in system settings.
- Storage media access uses Android 13+ granular media permissions (including selected-photo access on Android 14+) and the Storage Access Framework for user-selected folders.
- Duplicate deletion is never part of a scan. The user chooses the cleanup action, EVOLVE preserves the newest item as the default original, and Android presents its own approval UI before MediaStore deletion.
- The current cloud audit status remains pending until Google OAuth/API integration is configured. Local storage results must never be presented as Google Drive or Google Photos results.
