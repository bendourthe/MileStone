# Phase 2 Evidence: Sign-In Context, Deadline, and Method Router

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 2 (T006 to T011).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (router, deadline, session, protocol, inbox, support, all SyncManager suites, Room, migration, recovery) | 281 tests, 0 failures |
| Emulator fixtures | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=...BridgeFixtureTest` on `emulator-5554` | 63 tests, 0 failures |
| Lint | `.\gradlew.bat -q lintDebug` | exit 0 |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

Functional exercise (gate 5): the real `LoginBridge`, `BridgeSession` and `extract.js` ran on the emulator.

- On an approval-only page with no presence, the router pressed "Try another way", chose the texted code, entered it and read the balance. There were zero approval clicks and one text click, and `succeededMethod` is `SMS_CODE`.
- When the text never arrived, the sign-in moved to the emailed code: the code sources requested were SMS then MAIL, and `succeededMethod` is `EMAIL_CODE`.
- A rejected code ended as `CODE_REJECTED` after one submission.
