# Phase 3 Evidence: App Approval with One Tap

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 3 (T012 to T015).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (`DashboardScreenTest`, `PresenceGateTest`, `BridgeSession*`, `ForegroundSyncObserverTest`, `KeepAlive*`, `DashboardViewModelTest`, `SyncManager*`) | 207 tests, 0 failures |
| Emulator fixtures | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=...BridgeFixtureTest` on `emulator-5554` | 67 tests: 66 passed in the full run; `aPushAlreadySentIsReportedWithoutAnyClick` failed and passed alone after its update (see below) |
| Lint | `.\gradlew.bat -q lintDebug assembleDebug compileDebugAndroidTestKotlin` | exit 0, 0 error-level lint findings |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

## Stability gate

- `PresenceGateTest`:
  - Only an "Approve sign-in" tap for that program opens the 2-minute window. Another program's tap does not.
  - A second push within 10 minutes is refused, and so is a fourth push in a local day.
  - A push uses up the tap.
  - Counts restored from the row are honored.
- `anApprovalOnAServiceOwnedDisplayCompletesAfterTheActivityStops`: the sign-in runs on a `VirtualDisplayWebViewHost` the app owns. The test activity is moved to CREATED (ON_STOP) 2 s into the approval wait, and the fetch still returns `Success(4321)`.
- Approval fixtures (each asserts exactly one push, `window.approvals == 1`):
  - `approval-wait-success.html` reads the balance 4,321 after the simulated approval, with `succeededMethod = APP_APPROVAL`.
  - `approval-wait-never.html` expires and stops as `APPROVAL_NEEDED`, with the wait shortened to 4 s in the test.
  - `approval-denied.html` stops as `APPROVAL_NEEDED`.
- `appApprovalWithoutATapIsReportedAsApprovalNeeded`: with no presence, an approval-only page stops as `APPROVAL_NEEDED`.

## Functional exercise (gate 5)

- The real `LoginBridge`, `BridgeSession` and `extract.js` ran on the emulator. A sign-in allowed to use app approval sent one push, waited on the page without pressing anything, and read the balance once the fixture approved; the session recorded `APP_APPROVAL` as the method that succeeded. A push the site sent by itself logged `waiting for app approval up to 120 s`.
- The plan's expectation named the `method=APP_APPROVAL outcome=OK` and `password-fill` log lines. The tests assert the same facts directly (the balance, one push, the method that succeeded) instead of matching log text.
- `DashboardScreenTest.approvalNeededOffersOneTapThenNamesTheIssuerAppWhileWaiting`:
  - An `ApprovalNeeded` stop shows "Approve sign-in", and one tap reaches the start callback once.
  - While waiting, the tile shows "Approve in your Amex app", the button is gone, and Cancel reaches its callback.

## Changes during verification

- `aPushAlreadySentIsReportedWithoutAnyClick` (Phase 1) expected the log line `approval-pending`. Under D4, a push the site already sent is now waited for, so the test now expects `waiting for app approval up to 120 s`. The page has no controls, so no click is possible.
- A Robolectric run showed the startup restore of push counts throwing after the database closed. The app scope has no exception handler, so this would crash at startup on a phone. The restore now logs one line and continues. All 207 focused tests pass after the fix.
