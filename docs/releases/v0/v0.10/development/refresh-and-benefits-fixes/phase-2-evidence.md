# Phase 2 Evidence: Page-Scoped Background Refresh

Plan: `docs/releases/v0/v0.10/plans/v0.10.0-refresh-and-benefits-fixes.md`, Phase 2 (T007 to T012).

## Verification

Run from the worktree root in PowerShell:

| Check | Command | Result |
|---|---|---|
| Unit tests | `.\gradlew.bat -q testDebugUnitTest` | 1,146 tests, 0 failures, 0 errors |
| Lint | `.\gradlew.bat -q lintDebug` | 0 errors |
| Instrumented tests compile | `.\gradlew.bat -q compileDebugAndroidTestKotlin` | exit 0 |
| Debug build | `.\gradlew.bat -q assembleDebug` | exit 0 |
| Fast checks | `python scripts/build_handbooks.py`, then `python scripts/validate.py --profile fast --quiet` | `fast: PASS` |

## Stability gate

Every case is a test in `ScopedPageRefreshGateTest` (in `app/src/test/java/com/bendourthe/milestone/sync/ScopedPageRefreshTest.kt`). The fake benefits source tells `read()` from `readInventory()` and `readCard()`.

| Gate case | Test | Result |
|---|---|---|
| Programs starts 0 benefits and 0 offers reads | `programsPageStartsNoBenefitsOrOffersReads` | pass: only the session read |
| Benefits starts 0 offers reads | `benefitsPageStartsNoOffersReads` | pass: session read, then benefits |
| Offers starts 0 benefit-row reads (inventory allowed) | `offersPageReadsTheCardInventoryButWritesNoBenefitRows` | pass: inventory read, card list stored, no benefit rows |
| A single-card Benefits refresh starts 0 offers reads | `aSingleCardBenefitsRefreshStartsNoOffersRead` | pass |
| A narrower page joining wider work waits only for its own kinds | `aNarrowerPageJoiningWiderWorkWaitsOnlyForItsOwnKinds` | pass: the Benefits page completes while the wider run's offers read still runs |
| A Benefits page joining a balance-only run still reads benefits | `aBenefitsPageJoiningABalanceOnlyRunStillReadsBenefits` | pass: one shared session read |
| Stop cancels a shared sign-in only when no other page holds it | `stopOnOnePageKeepsASignInAnotherPageStillHolds`, `stopOnTheLastPageHoldingASignInCancelsIt` | pass |
| Programs, then Benefits, then Offers on a refused-password pause: at most 1 attempt | `aRefusedPasswordPauseGivesAtMostOneAttemptAcrossProgramsBenefitsAndOffers` | pass: 1 attempt |
| A service page refresh survives the activity leaving (2.3) | `aServicePageRefreshContinuesAfterTheActivityHostIsCleared` | pass |
| One service's cleanup leaves another service's work (the catch-up) running | `cleaningUpOneServiceLeavesAnotherServicesWorkRunning` | pass |

Other new tests:

- `PagePausesTest` (4 cases): the pause rule per page.
- `PendingPageRefreshTest` (6 cases): continue order, record round trip, discarding an unreadable or outdated record, a removed program, a page already refreshing, and the DataStore store.
- `PageRefreshTextTest` (2 cases): each page lists only its own updates and the saved-password line.
- `ManualOffersRefreshHostTest` (instrumented, compile-checked): the Offers notification now comes from the page builder; a new case checks the Benefits notification and its Stop action.

## Behavior changes found by the old tests

These existing tests encoded the cross-page behavior that ADR-0013 removes. Their expectations changed; no test was deleted in this step.

- `ScopedPageRefreshTest.selectedCardRequestsCompleteWithoutWaitingForAnotherCardsRequest`: the Benefits card refresh no longer reads that card's offers.
- `ScopedPageRefreshTest.selectedProgramNeverRefreshesAnotherBenefitsProgram`: a Benefits program refresh reads no offers.
- `ScopedPageRefreshTest.selectedCardDoesNotReplaceTheInventoryOrWriteAnotherCardsBenefitsOrOffers`: no offers or offer actions from a Benefits card refresh.
- `SyncManagerOffersTest`: two tests adapted and five cross-page tests deleted earlier in this phase (listed in the Phase 2 history). `stoppingAServiceBeforeItOwnsWorkLeavesAnAutomaticOffersReadRunning` now calls the owner-scoped `cancelServiceWork`.

`manualOffersKeepsItsHostAndProgressAcrossActivityStopButUserCanStop` caught a real defect during the phase: a service page's per-program request jobs were not kept through an activity stop. Fixed by registering each child job with the page's service host.

## Device check

Emulator `emulator-5554` only. The owner's phone was connected over wireless debugging during this check and was not used.

- The debug build installs (`adb install -r`, `Success`) and opens on the Programs page; the crash buffer is empty.
- The merged debug manifest declares `com.bendourthe.milestone.sync.background.ManualPageRefreshService`, `exported="false"`, `foregroundServiceType="dataSync"`.

## Not exercised

- **Page refresh, leaving the app, and the force-stop prompt on a device**: the emulator has no signed-in program, so Refresh is disabled (observed: the Programs page shows "No programs yet" and tapping Refresh opens nothing). Signing the emulator in to a real issuer is out of bounds for this phase. Covered by the unit tests above; the end-to-end check moves to the last phase's human testing on the owner's phone, after the 72-hour v0.9.0 test ends.
