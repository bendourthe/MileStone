# Phase 4 Evidence: Sign-In Lanes

Plan: [v0.9.0-sign-in-robustness.md](../../plans/v0.9.0-sign-in-robustness.md), Phase 4 (T016 to T018).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (`SyncLanesTest`, `SyncManager*`, `DashboardViewModelTest`, `DashboardScreenTest`, `HeadlessWebViewBalanceSourceTest`, `KeepAlive*`, `ForegroundSyncObserverTest`) | 186 tests, 0 failures |
| JVM full suite | `.\gradlew.bat -q testDebugUnitTest` | 1,090 tests, 0 failures |
| Emulator | `.\gradlew.bat :app:connectedDebugAndroidTest -P...class=...BridgeFixtureTest#aRefreshOverFixtureProgramsLogsEachStepsWaitAndWorkInsideItsBudget` on `emulator-5554` | pass |
| Lint and builds | `.\gradlew.bat -q lintDebug assembleDebug compileDebugAndroidTestKotlin` | exit 0, 0 error-level lint findings |
| Fast profile | `python scripts/validate.py --profile fast --quiet` | PASS (after `build_handbooks.py`) |

## Stability gate

The tests use virtual time.

- B's session read finishes while A holds the long-read lane for 8 minutes:
  - `SyncLanesTest.sessionReadsAndSignInsStartAtOnceWhileBothLongReadsRunForEightMinutes`: both long-read slots are held for 480 s; two session reads, a background sign-in and a user sign-in all start at time 0 and finish by 1,001 ms.
  - `SyncManagerBenefitsTest.anotherProgramsRefreshFinishesWhileAnEightMinuteBenefitsReadRuns`: another program's refresh finishes in under 1 s while an 8-minute Benefits read runs.
- Three programs sign in while a long read runs: `threeBackgroundSignInsTakeTurnsBesideALongReadAndNeverWaitForIt` finishes at 180 s (3 x 60 s) while the long read is still active.
- A user-started sign-in starts before queued background sign-ins: `aUserSignInStartsBeforeQueuedBackgroundSignIns`. Order: bg-B, user-E, user-F, bg-C, bg-D.
- Tap-free programs go first: `queuedBackgroundSignInsRunTapFreeProgramsFirstThenInArrivalOrder` (lanes), and `SyncManagerTest.backgroundSignInsRunTapFreeProgramsBeforeOneThatLastNeededApproval` (the program with `preferredMethod = APP_APPROVAL` signs in last).
- A sign-in waits for its own program without holding a slot: `aSignInWaitingForItsOwnProgramsStepHoldsNoSignInSlot`. The plan named the program's long read; long reads take no program lock (see the Phase 4 history Plan delta), so the case is proved against the program's own session read.
- No deadlock: `everyMixOfStepsAndProgramsFinishesWithoutDeadlock` runs 60 steps of every kind over three programs, with priorities and mid-run cancellations. Every job ends, and every step that was not cancelled ran.
- Cancellation: `aCancelledWaiterLeavesItsQueueAndTheSlotPassesOn`.
- Waiting state: `SyncManagerTest.aQueuedSignInSaysItIsWaitingUntilItsSlotFrees` shows `WaitingToSignIn`, then `Syncing`. `DashboardViewModelTest` shows "Waiting to sign in".

## Functional exercise (gate 5)

The real `SyncManager`, `SyncLanes`, `HeadlessWebViewBalanceSource` and `VirtualDisplayWebViewHost` ran on the emulator. Two fixture programs connected at the same time, then a full user Refresh ran. The app's diagnostics log recorded:

```
fixture-lane-a sign-in wait=64 work=5915
fixture-lane-a session-read wait=0 work=4757
fixture-lane-b sign-in wait=1 work=6327
fixture-lane-b session-read wait=0 work=3962
```

Both user sign-ins ran at once. Each step's `work` is inside its budget (180,000 ms for a sign-in, 30,000 ms for a read), and the test asserts this.

## Known gaps

- DF-40 is resolved.
