# Phase 1 Evidence: Method Inventory, Challenge Stop, and Pause State

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 1 (T001 to T005).
Worktree: `C:/Users/BEDOURTHE/.worktrees/milestone/2026-12-15-v0.9.0-sign-in-robustness`, branch `feat/v0.9.0-sign-in-robustness`, base `271a931`.

## Per-Program Method Table

Built from `docs/handbooks/sign-in-recovery.md`, the v0.9 known-gaps ledger, ADR-0004 and ADR-0005, and the owner's 2026-12-12 diagnostics summary. No private fixture was opened. "Not yet observed" means no record names the methods; the Phase 1 `methods=` log lines on the owner's phone (Phase 9.9) fill those cells.

| Program | Methods seen in records | Tap-free methods | Expected result after v0.9.0 |
|---|---|---|---|
| amex | App approval (offered on 2026-12-12, `appOption=1`), texted code | Texted code (with text reading on) | Automatic by texted code; app approval as the one-tap fallback |
| chase | Mobile-app push approval (owner, 2026-11-22) | Not yet observed | One tap unless the page offers a texted code |
| capitalone | Verification site after the password (G12); methods not captured | Not yet observed | Depends on the Phase 8.2 shape |
| delta | Password only in recorded sign-ins | Password | Automatic |
| united | Password; texted code expected by keyword | Texted code | Automatic |
| alaska | Texted code (keywords alaska, atmos) | Texted code | Automatic |
| aeroplan | Form opens from a button (G14); verification not observed | Not yet observed | Depends on Phase 8.1 |
| marriott | Password; verification not observed | Password | Automatic |
| hyatt | Emailed link, passkey, or password route; Kasada challenge on the emulator (G16) | Password route | Automatic on a device; the emulator gets Kasada |
| hilton | Password; verification not observed | Password | Automatic |

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (11 class filters) | 170 tests, 14 classes, 0 failures |
| Emulator fixtures | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=...BridgeFixtureTest` on `emulator-5554` | 56 tests, 0 failures |
| Lint | `.\gradlew.bat -q lintDebug` | exit 0 |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

Functional exercise (gate 5): the real `LoginBridge` and `extract.js` ran against the new fixtures on the emulator. The diagnostics log recorded `methods=APP_APPROVAL:1 another=0 inventory=1` for the Amex-style approval-only page, which the old pattern did not recognize. A checkbox challenge ended as `CHALLENGE` with `0` submissions and an empty password box.
