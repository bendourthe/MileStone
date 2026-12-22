# Phase 5 Evidence: Background Re-Sign-In

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 5 (T019 to T022). Decision: [ADR-0012](../../../../../decisions/0012-background-sign-in-and-method-fallback.md).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (`SyncManager*`, `KeepAlive*`, `TinkSessionStore*`, `SignInFlowRecovery*`, `PresenceGate*`, `ForegroundSyncObserver*`, `DashboardViewModelTest`, `BackgroundSignInPolicyTest`) | 205 tests, 0 failures |
| JVM full suite | `.\gradlew.bat -q testDebugUnitTest` | 1,107 tests, 0 failures |
| Emulator | `BridgeFixtureTest#aKeepAliveReadOnASignInFormSignsInOnceAndTheNextRunReadsTheLiveSession` on `emulator-5554` | pass |
| Debug receiver | `adb shell am broadcast -a com.bendourthe.milestone.debug.END_SESSION -n com.bendourthe.milestone/.DebugEndSessionReceiver --es program <id>` against the installed debug build | handled, see below |
| Manifests | `.\gradlew.bat -q :app:processBenchmarkMainManifest :app:processCaptureMainManifest`, plus the debug merged manifest | receiver only in debug, with `android.permission.DUMP` |
| Lint and builds | `.\gradlew.bat -q lintDebug assembleDebug compileDebugAndroidTestKotlin` | exit 0, 0 error-level lint findings |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

## Stability gate

| Gate case | Test |
|---|---|
| A `KEEP_ALIVE` read landing on a sign-in form signs in once and starts a new session | `SyncManagerBackgroundSignInTest.aKeepAliveReadThatLandsSignedOutSignsInOnceAndStartsANewSession` |
| A second keep-alive in the same session-end generation does not sign in | `aSecondKeepAliveForTheSameSessionEndDoesNotSignIn` (two reads, one sign-in, outcome `timeout` stored); `BackgroundSignInPolicyTest.oneAttemptPerSessionEndThenANewSessionAllowsTheNext` |
| A timeout, network error, or unknown page never signs in | `aTimeoutANetworkErrorOrAnUnknownPageNeverSignsIn` (timeout, network, unparseable, needs attention) |
| A paused program is skipped | `aPausedProgramIsSkipped` (no claim recorded); `aPausedOrMissingSignInAndALateRunNeverClaimTheSessionEnd` |
| A fourth attempt in a day and any attempt at 23:00 are refused | `aFourthAttemptInADayIsRefusedAndTheNextDayStartsOver`; `quietHoursRunFromTenAtNightToSevenInTheMorning` (22:00, 23:00, 02:30, 06:59 refused; 07:00 allowed); `anAttemptAtElevenAtNightIsRefused` |
| App approval is never chosen in the background | `theBackgroundIsNeverPresentSoAppApprovalIsNeverChosen` (presence gate true, sign-in context presence false) |
| An auto-push page waits, then sets `ApprovalNeeded` quietly | `anAutoPushThatExpiresLeavesApprovalNeededOnTheTileWithoutANotification`; the 120 s wait without a click is the Phase 3 emulator test `aPushAlreadySentIsReportedWithoutAnyClick` |
| An attempt cut off by process death shows "Interrupted" | `anAttemptCutOffByProcessDeathShowsInterruptedOnTheNextKeepAlive`; `anAttemptThatNeverFinishedIsShownAsInterruptedOnceAndNeverTriedAgain` |
| A user Refresh after the password was sent joins with one password fill and gains presence | `aTileRefreshAfterThePasswordWasSentJoinsWithOnePasswordFillAndGainsPresence`; `anAppOpenAfterThePasswordWasSentJoinsWithoutPresence`; `aConnectAfterThePasswordWasSentJoinsAndReturnsTheBackgroundResult` |

Mutation check: disabling the join branch in `SyncManager.start()` made both join tests fail. The file was restored byte for byte.

## Functional exercise (gate 5)

Real `SyncManager`, `HeadlessWebViewBalanceSource`, `VirtualDisplayWebViewHost`, Tink session store, Room accounts and `BackgroundSignInPolicy` on the emulator. The fixture program's balance page showed its sign-in form; the next run's showed the balance, as a live session would:

```
fixture-keepalive refresh session-read finished: outcome=signed-out
fixture-keepalive background sign-in allowed
fixture-keepalive sign-in starting: reason=KEEP_ALIVE signIn=true
fixture-keepalive refresh sign-in finished: outcome=success
fixture-keepalive refresh session-read finished: outcome=success
```

One `reason=KEEP_ALIVE signIn=true` line, a balance of 9,876 after the sign-in, and no sign-in on the next run (balance 142,500 read from the live session). The test fixed its clock, so `elapsedMs` reads 0.

Debug receiver on the installed debug build:

```
amex debug end-session: no session profile to erase
Debug end-session ignored: unknown program
```

- The broadcast without `-n` was not delivered, because a receiver declared in the manifest needs an explicit component.
- The first receiver version crashed the process on a profile that was never created. It now checks `profileNames()` first (known gap DF-43 covers `SessionProfiles.signOut`).
