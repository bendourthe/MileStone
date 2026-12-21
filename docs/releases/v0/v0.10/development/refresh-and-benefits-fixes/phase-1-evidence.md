# Phase 1 Evidence: Refresh on Schedule or Request

Plan: [v0.10.0-refresh-and-benefits-fixes.md](../../plans/v0.10.0-refresh-and-benefits-fixes.md), Phase 1 (T001 to T006). Decision: [ADR-0013](../../../../../decisions/0013-refresh-on-schedule-or-request.md). Worktree `C:/Users/BEDOURTHE/.worktrees/milestone/2026-12-16-v0.10.0-refresh-and-benefits-fixes`, branch `feat/v0.10.0-refresh-and-benefits-fixes`, based on the v0.9.0 branch at `3f736b1` (owner decision, 2026-12-16).

## Verification

| Check | Command | Result |
|---|---|---|
| JVM focused | `.\gradlew.bat -q testDebugUnitTest --tests` (`SyncManager*`, `SyncRunLogTest`, `*Settings*`, `ForegroundSyncObserver*`, `*Dashboard*`, `KeepAlive*`) | 205 tests, 0 failures |
| Emulator open behavior | v0.10.0 debug build on `emulator-5554`; open and leave the app 3 times; `adb logcat -d -s MileStoneSync` | one `Refresh SCHEDULED: none` (the first open's catch-up, period unclaimed), no refresh on the 2nd and 3rd opens, 0 crashes |

## Stability gate

| Gate case | Test |
|---|---|
| Resume with the period claimed starts zero fetches | `SyncManagerTest.aSecondScheduledRunInTheSamePeriodStartsNoFetch` |
| Two back-to-back opens, or an open while the alarm fires, give at most one run per period | `SyncRunLogTest.onlyTheFirstClaimOfAPeriodWinsAndTheNextPeriodCanBeClaimed`, `twoCallersClaimingAtOnceGetOneSuccess`; emulator (3 opens, 1 run) |
| Upgrade without a stored claim; clock moved back | `anUpgradeWithNoStoredClaimCountsAsClaimedOnlyWhenEveryAccountWasTriedThisPeriod`, `anUpgradeWithAnAccountNotTriedThisPeriodRunsTheCatchUp`, `aClaimLaterThanNowMeansTheClockMovedBackAndCountsAsClaimed` |
| A catch-up never signs in to a program paused after a refused password | `SyncManagerTest.aScheduledRunRetriesUnfinishedSignInsButNeverAPausedRefusedPassword` |
| The scheduled run awaits Benefits and Offers before the host is released | `SyncManagerBenefitsTest.aScheduledRunReturnsOnlyAfterItsBenefitsReadHasStoredTheCards`; `KeepAliveService` joins `refreshAll` before clearing `backgroundHost` |
| KEEP_ALIVE never signs in | Superseded by ADR-0012 (v0.9.0): the keep-alive signs in once per session end within its cap; its tests stay green (`SyncManagerBackgroundSignInTest`) |

## ON_START users and their disposition

| User | Disposition |
|---|---|
| `AppContainer.refreshOnOpen` `refreshAll(ON_START, ...)` | Removed: the open does local work, then at most one catch-up (`KeepAliveService.startCatchUp`) |
| `SyncManager.isEligible` ON_START branch (current balance, backoff, flow-update bypass) | Deleted: the SCHEDULED rule retries every failed program once per period, so a program released by a flow update is retried there |
| `refreshAll(recoverAfterFlowUpdate)` | Parameter removed; `SignInFlowRecovery.prepare` still releases the vault for the next run |
| `_recoveringOnOpen` / `recoveringOnOpen` | Removed from `SyncManager` and `MainActivity`; `DashboardViewModel`'s parameter keeps its default `false` (dead handling left for the Phase 6 refactor) |
| `refreshOffers` default reason | ON_START changed to MANUAL (callers: card matched, post-inventory read) |
| `refreshOffersAll` (app-open Offers pass) | Deleted |
| `startOffers(fromAppOpen)` and the matching `refreshOffers` guard | Kept as "automatic run" guards (`reason != MANUAL`), so a scheduled run never starts a second Offers pass beside the user's |
| `RefreshReason.ON_START` | Removed from the enum |

## Tests changed

- ON_START became SCHEDULED in the test sources (63 uses).
- `refreshOffersAll()` became the helper `automaticOffers(manager)`: `refreshOffers(id, reason = SCHEDULED)` for each account.
- **Deleted**, as they tested removed app-open behavior:
  - `openingDefersARecentIssueEvenWhenTheBalanceIsCurrent`;
  - `openingRecoversFailedAndSignedOutAccountsWithoutRefreshingCurrentHealthyBalances`;
  - `openingDoesNotRepeatARecentFailedRecoveryButManualRefreshStillRuns`;
  - `theQualifiedDeltaUpdateChecksAnOldTimeoutBeforeAnySignIn`;
  - `theQualifiedAeroplanUpdateBypassesBackoffButStillChecksTheSessionFirst`;
  - `offersDoNotRestartAFailedSignInDuringItsCooldown`, replaced by the once-per-period claim test.
- **Rewritten**: `aQualifiedFlowUpdateRetriesOnlyTheReleasedOlderUnfinishedStop` became `aScheduledRunRetriesUnfinishedSignInsButNeverAPausedRefusedPassword`. Removing the flow-update argument and the second automatic pass trimmed `aQualifiedDeltaSessionTimeoutStillCannotSubmitCredentials` and `manualOffersRetriesARecentAutomaticSignInFailureWithoutRelaxingAutomaticCooldown`.
- **Timing changed by design** (a scheduled run now waits for its Benefits work): `cancellingTheProgramCancelsItsBenefitsReadAndWritesNothing` now starts with a manual refresh, and `verifyManualRefreshJoiningStartupOff` waits for the read to start instead of joining the run.
- `DataStoreSettingsRepositoryTest.offersRefreshDefaultsOnAndPersistsIndependentlyOfGlobalSchedule` was removed with the setting, and the fakes lost its two members.

## Not exercised

- The forced alarm on a device: `ScheduledRefreshScheduler`'s receiver is not exported, so the shell cannot fire it. The scheduled path is covered by the JVM tests and by the emulator catch-up, which runs the same `refreshAll(SCHEDULED)` in `KeepAliveService`.
